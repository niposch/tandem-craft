package dev.tandemcraft.network;

import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.session.ConnectionState;
import dev.tandemcraft.session.PlayerSlot;
import dev.tandemcraft.session.SplitSessionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ResolvedServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerNameResolver;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages secondary player network connections for both singleplayer ({@link net.minecraft.client.server.IntegratedServer}
 * in-memory Netty local channels) and external offline-mode multiplayer servers (TCP Netty connections).
 */
public final class SessionConnector {
    private static final Logger LOGGER = LoggerFactory.getLogger("TandemCraft/Network");
    private static final SessionConnector INSTANCE = new SessionConnector();

    private @Nullable SocketAddress integratedServerLocalAddress;
    private final Map<Connection, PlayerSlot> connectionToSlot = new ConcurrentHashMap<>();

    private SessionConnector() {}

    public static SessionConnector get() {
        return INSTANCE;
    }

    public void setIntegratedServerLocalAddress(@Nullable SocketAddress address) {
        this.integratedServerLocalAddress = address;
    }

    public @Nullable SocketAddress integratedServerLocalAddress() {
        return integratedServerLocalAddress;
    }

    public Optional<PlayerSlot> findSlotForConnection(Connection connection) {
        return Optional.ofNullable(connectionToSlot.get(connection));
    }

    public void unregisterConnection(Connection connection) {
        if (connection != null) {
            connectionToSlot.remove(connection);
        }
    }

    /**
     * Initiates a secondary player's connection to either the local IntegratedServer
     * or an external multiplayer server without blocking the render thread.
     */
    public void connectSecondarySlot(PlayerSlot slot, WorldConnectionTarget target) {
        if (slot.isPrimary()) return;

        Minecraft minecraft = Minecraft.getInstance();
        slot.context().disconnectNetwork(Component.literal("Reconnecting"));
        slot.context().ensureSecondaryRenderComponents(minecraft, slot);
        slot.setConnectionState(ConnectionState.CONNECTING);

        if (target instanceof WorldConnectionTarget.LocalIntegratedServer localTarget) {
            connectLocal(minecraft, slot, localTarget.localAddress());
        } else if (target instanceof WorldConnectionTarget.RemoteServer remoteTarget) {
            connectRemoteAsync(minecraft, slot, remoteTarget.address(), remoteTarget.serverData());
        }
    }

    private void connectLocal(Minecraft minecraft, PlayerSlot slot, SocketAddress localAddress) {
        try {
            LOGGER.info("Connecting secondary slot {} ({}) to local IntegratedServer", slot.playerNumber(), slot.displayName());
            Connection connection = Connection.connectToLocalServer(localAddress);
            beginLoginHandshake(minecraft, slot, connection, null, "local", 0);
        } catch (Throwable t) {
            LOGGER.error("Failed to connect secondary slot {} to IntegratedServer", slot.playerNumber(), t);
            slot.setConnectionState(ConnectionState.DISCONNECTED);
        }
    }

    private void connectRemoteAsync(Minecraft minecraft, PlayerSlot slot, ServerAddress serverAddress, ServerData serverData) {
        LOGGER.info("Resolving remote server {}:{} for secondary slot {} ({})",
                serverAddress.getHost(), serverAddress.getPort(), slot.playerNumber(), slot.displayName());

        Thread connectorThread = new Thread(() -> {
            try {
                Optional<InetSocketAddress> resolved = ServerNameResolver.DEFAULT
                        .resolveAddress(serverAddress)
                        .map(ResolvedServerAddress::asInetSocketAddress);

                if (resolved.isEmpty()) {
                    LOGGER.error("Could not resolve host {} for slot {}", serverAddress.getHost(), slot.playerNumber());
                    minecraft.execute(() -> slot.setConnectionState(ConnectionState.DISCONNECTED));
                    return;
                }

                InetSocketAddress inetAddress = resolved.get();
                Connection connection = Connection.connectToServer(inetAddress, minecraft.options.useNativeTransport(), null);
                minecraft.execute(() -> beginLoginHandshake(
                        minecraft,
                        slot,
                        connection,
                        serverData,
                        serverAddress.getHost(),
                        serverAddress.getPort()
                ));
            } catch (Throwable t) {
                LOGGER.error("Failed to connect secondary slot {} to remote server {}", slot.playerNumber(), serverAddress, t);
                minecraft.execute(() -> slot.setConnectionState(ConnectionState.DISCONNECTED));
            }
        }, "TandemCraft-Connector-" + slot.playerNumber());
        connectorThread.setDaemon(true);
        connectorThread.start();
    }

    private void beginLoginHandshake(
            Minecraft minecraft,
            PlayerSlot slot,
            Connection connection,
            @Nullable ServerData serverData,
            String hostName,
            int port
    ) {
        connectionToSlot.put(connection, slot);
        slot.context().setPendingConnection(connection);

        ClientHandshakePacketListenerImpl loginListener = new ClientHandshakePacketListenerImpl(
                connection,
                minecraft,
                serverData,
                null,
                false,
                Duration.ZERO,
                status -> LOGGER.debug("[Slot {}] Login status: {}", slot.playerNumber(), status.getString()),
                null
        );

        connection.initiateServerboundPlayConnection(hostName, port, loginListener);
        AccountSession account = slot.accountSession();
        connection.send(new ServerboundHelloPacket(account.username(), account.uuid()));
    }

    /**
     * Ticks all active and pending secondary network connections inside each slot's {@link ContextManager} scope.
     */
    public void tickSecondaryConnections() {
        for (PlayerSlot slot : SplitSessionManager.get().secondarySlots()) {
            Connection conn = activeConnection(slot);
            if (conn == null) continue;

            try (ContextManager.Scope ignored = ContextManager.push(slot, false)) {
                if (conn.isConnected()) {
                    conn.tick();
                    PacketListener listener = conn.getPacketListener();
                    if (listener instanceof ClientPacketListener playListener) {
                        slot.context().setPacketListener(playListener);
                        slot.context().setPendingConnection(null);
                        boolean hasPlayer = Minecraft.getInstance().player != null || slot.context().player() != null;
                        if (slot.connectionState() != ConnectionState.CONNECTED && hasPlayer) {
                            slot.setConnectionState(ConnectionState.CONNECTED);
                            SplitSessionManager.get().recomputeLayout();
                            LOGGER.info("Secondary slot {} ({}) entered world!", slot.playerNumber(), slot.displayName());
                        }
                    }
                } else {
                    conn.handleDisconnection();
                    unregisterConnection(conn);
                    slot.context().setPendingConnection(null);
                    slot.context().setPacketListener(null);
                    if (slot.connectionState() == ConnectionState.CONNECTED || slot.connectionState() == ConnectionState.CONNECTING) {
                        slot.setConnectionState(ConnectionState.DISCONNECTED);
                        SplitSessionManager.get().recomputeLayout();
                    }
                }
            } catch (Throwable t) {
                LOGGER.error("Error ticking connection for secondary slot {}", slot.playerNumber(), t);
            }
        }
    }

    private @Nullable Connection activeConnection(PlayerSlot slot) {
        if (slot.context().packetListener() != null) {
            return slot.context().packetListener().getConnection();
        }
        if (slot.context().player() != null && slot.context().player().connection != null) {
            slot.context().setPacketListener(slot.context().player().connection);
            return slot.context().player().connection.getConnection();
        }
        return slot.context().pendingConnection();
    }
}

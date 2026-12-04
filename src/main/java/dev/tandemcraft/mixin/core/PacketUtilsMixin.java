package dev.tandemcraft.mixin.core;

import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.mixin.accessor.ClientHandshakePacketListenerAccessor;
import dev.tandemcraft.network.SessionConnector;
import dev.tandemcraft.session.PlayerSlot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.server.RunningOnDifferentThreadException;
import net.minecraft.util.thread.BlockableEventLoop;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

/**
 * Intercepts {@link PacketUtils#ensureRunningOnSameThread} so that packets arriving on Netty IO threads
 * for secondary split-screen connections execute on the Render thread strictly inside that player's
 * {@link ContextManager} scope (covering login, configuration, and play phases).
 */
@Mixin(PacketUtils.class)
public abstract class PacketUtilsMixin {
    private static final Logger TANDEM_LOGGER = LoggerFactory.getLogger("TandemCraft/PacketUtils");

    @Inject(
            method = "ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/util/thread/BlockableEventLoop;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private static <T extends PacketListener> void tandem$routeSecondaryPacketOnMainThread(
            Packet<T> packet,
            T listener,
            BlockableEventLoop<?> engine,
            CallbackInfo ci
    ) {
        if (!(engine instanceof Minecraft)) {
            return;
        }
        Connection connection = tandem$extractConnection(listener);
        if (connection == null) {
            return;
        }
        Optional<PlayerSlot> slotOpt = SessionConnector.get().findSlotForConnection(connection);
        if (slotOpt.isEmpty() || slotOpt.get().isPrimary()) {
            return;
        }

        PlayerSlot slot = slotOpt.get();
        if (!engine.isSameThread()) {
            engine.executeIfPossible(() -> {
                if (listener.shouldHandleMessage(packet)
                        && SessionConnector.get().findSlotForConnection(connection).filter(s -> s == slot).isPresent()) {
                    try (ContextManager.Scope ignored = ContextManager.push(slot, false)) {
                        packet.handle(listener);
                    } catch (Throwable t) {
                        TANDEM_LOGGER.error("Error handling packet {} for secondary slot {}",
                                packet.getClass().getSimpleName(), slot.playerNumber(), t);
                    }
                }
            });
            ci.cancel();
            throw RunningOnDifferentThreadException.RUNNING_ON_DIFFERENT_THREAD;
        }
    }

    private static @Nullable Connection tandem$extractConnection(PacketListener listener) {
        if (listener instanceof ClientCommonPacketListenerImpl common) {
            return common.getConnection();
        }
        if (listener instanceof ClientHandshakePacketListenerImpl handshake) {
            return ((ClientHandshakePacketListenerAccessor) handshake).tandem$getConnection();
        }
        return null;
    }
}

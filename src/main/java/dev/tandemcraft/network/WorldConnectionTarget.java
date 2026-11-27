package dev.tandemcraft.network;

import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

import java.net.SocketAddress;

/**
 * Target world that secondary split-screen players connect to when joining Player 1's session.
 */
public sealed interface WorldConnectionTarget permits
        WorldConnectionTarget.LocalIntegratedServer,
        WorldConnectionTarget.RemoteServer {

    record LocalIntegratedServer(SocketAddress localAddress) implements WorldConnectionTarget {}

    record RemoteServer(ServerAddress address, ServerData serverData) implements WorldConnectionTarget {}
}

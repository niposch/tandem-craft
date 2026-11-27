package dev.tandemcraft.network;

import net.minecraft.client.User;

import java.util.UUID;

/**
 * Player identity & authentication session for a local split-screen slot.
 * Milestone 1 ships {@link OfflineAccountProvider}; Milestone 2 adds Microsoft OAuth2.
 */
public interface AccountSession {
    String username();

    UUID uuid();

    boolean isOnlineAuthenticated();

    /**
     * Converts this session into a Minecraft {@link User} object for login handshakes.
     */
    User toMinecraftUser();
}

package dev.tandemcraft.network;

import net.minecraft.client.User;
import net.minecraft.core.UUIDUtil;

import java.util.Optional;
import java.util.UUID;

/**
 * Offline account provider generating standard deterministic offline Minecraft UUIDs.
 */
public final class OfflineAccountProvider implements AccountProvider {
    public static final OfflineAccountProvider INSTANCE = new OfflineAccountProvider();

    private OfflineAccountProvider() {}

    @Override
    public String id() {
        return "offline";
    }

    @Override
    public AccountSession createSession(String username) {
        String sanitized = sanitizeUsername(username);
        UUID uuid = UUIDUtil.createOfflinePlayerUUID(sanitized);
        return new OfflineAccountSession(sanitized, uuid);
    }

    public static String sanitizeUsername(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Player2";
        }
        String cleaned = raw.replaceAll("[^a-zA-Z0-9_]", "");
        if (cleaned.isEmpty()) {
            return "Player2";
        }
        return cleaned.length() > 16 ? cleaned.substring(0, 16) : cleaned;
    }

    public record OfflineAccountSession(String username, UUID uuid) implements AccountSession {
        @Override
        public boolean isOnlineAuthenticated() {
            return false;
        }

        @Override
        public User toMinecraftUser() {
            return new User(username, uuid, "", Optional.empty(), Optional.empty(), User.Type.LEGACY);
        }
    }
}

package dev.tandemcraft.network;

/**
 * Pluggable account provider interface (Offline in M1, Microsoft OAuth2 in M2).
 */
public interface AccountProvider {
    String id();

    AccountSession createSession(String username);
}

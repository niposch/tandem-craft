package dev.tandemcraft.session;

/**
 * Lifecycle state of a local split-screen player slot.
 */
public enum ConnectionState {
    PRIMARY("tandemcraft.status.primary"),
    READY("tandemcraft.status.ready"),
    CONNECTING("tandemcraft.status.connecting"),
    CONNECTED("tandemcraft.status.connected"),
    DISCONNECTED("tandemcraft.status.disconnected");

    private final String translationKey;

    ConnectionState(String translationKey) {
        this.translationKey = translationKey;
    }

    public String translationKey() {
        return translationKey;
    }

    public boolean isRenderable() {
        return this == PRIMARY || this == CONNECTED;
    }
}

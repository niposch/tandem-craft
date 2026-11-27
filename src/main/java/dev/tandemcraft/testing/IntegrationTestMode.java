package dev.tandemcraft.testing;

/**
 * Controls non-disruptive automated integration test execution inside a real Minecraft client
 * (hidden GLFW window, no OS cursor grab, muted audio).
 * Activated via {@code -Dtandemcraft.integrationTest=true}.
 */
public final class IntegrationTestMode {
    private static final boolean ENABLED = Boolean.getBoolean("tandemcraft.integrationTest");

    private IntegrationTestMode() {}

    public static boolean isEnabled() {
        return ENABLED;
    }
}

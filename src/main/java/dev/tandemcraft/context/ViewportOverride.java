package dev.tandemcraft.context;

import dev.tandemcraft.session.ViewportRect;

/**
 * Active virtual window dimensions spoofed while ticking or rendering a specific split-screen viewport.
 * Keeps per-player HUDs, menus, projection matrices, and virtual cursors scaled to their own pane.
 */
public final class ViewportOverride {
    private static ViewportOverride active = null;

    private final int physicalWidth;
    private final int physicalHeight;
    private final double guiScale;
    private final int guiScaledWidth;
    private final int guiScaledHeight;

    public ViewportOverride(ViewportRect rect, double baseGuiScale, int guiScaleOverride) {
        this.physicalWidth = Math.max(1, rect.width());
        this.physicalHeight = Math.max(1, rect.height());
        this.guiScale = computeEffectiveGuiScale(physicalWidth, physicalHeight, baseGuiScale, guiScaleOverride);
        this.guiScaledWidth = Math.max(1, (int) Math.ceil(physicalWidth / this.guiScale));
        this.guiScaledHeight = Math.max(1, (int) Math.ceil(physicalHeight / this.guiScale));
    }

    public static double computeEffectiveGuiScale(int width, int height, double baseScale, int override) {
        if (override > 0) {
            return override;
        }
        int autoScale = 1;
        while (autoScale < Math.max(1, (int) Math.round(baseScale))
                && width / (autoScale + 1) >= 260
                && height / (autoScale + 1) >= 200) {
            autoScale++;
        }
        return Math.max(1.0, autoScale);
    }

    public static ViewportOverride current() {
        return active;
    }

    public static boolean isActive() {
        return active != null;
    }

    public static Scope push(ViewportOverride override) {
        ViewportOverride previous = active;
        active = override;
        return () -> active = previous;
    }

    public int physicalWidth() {
        return physicalWidth;
    }

    public int physicalHeight() {
        return physicalHeight;
    }

    public double guiScale() {
        return guiScale;
    }

    public int guiScaledWidth() {
        return guiScaledWidth;
    }

    public int guiScaledHeight() {
        return guiScaledHeight;
    }

    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}

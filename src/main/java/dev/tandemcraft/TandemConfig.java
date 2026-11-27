package dev.tandemcraft;

import dev.tandemcraft.session.SplitLayoutMode;

/**
 * Runtime configuration for Tandem Craft (Milestone 1).
 * Kept simple and mutable so the Split-Screen Hub can update settings live without restart.
 */
public final class TandemConfig {
    private static final TandemConfig INSTANCE = new TandemConfig();

    private SplitLayoutMode layoutMode = SplitLayoutMode.AUTO;
    private boolean smartPauseEnabled = true;
    private boolean dropInWithStartEnabled = true;
    private boolean showSlotBadges = true;
    private int dividerWidthPx = 4;
    private int dividerColorArgb = 0xFF14181F;
    private int maxPlayers = 4;

    private TandemConfig() {}

    public static TandemConfig get() {
        return INSTANCE;
    }

    public SplitLayoutMode layoutMode() {
        return layoutMode;
    }

    public void setLayoutMode(SplitLayoutMode layoutMode) {
        this.layoutMode = layoutMode != null ? layoutMode : SplitLayoutMode.AUTO;
    }

    public void cycleLayoutMode() {
        SplitLayoutMode[] values = SplitLayoutMode.values();
        this.layoutMode = values[(this.layoutMode.ordinal() + 1) % values.length];
    }

    public boolean smartPauseEnabled() {
        return smartPauseEnabled;
    }

    public void setSmartPauseEnabled(boolean smartPauseEnabled) {
        this.smartPauseEnabled = smartPauseEnabled;
    }

    public boolean dropInWithStartEnabled() {
        return dropInWithStartEnabled;
    }

    public void setDropInWithStartEnabled(boolean dropInWithStartEnabled) {
        this.dropInWithStartEnabled = dropInWithStartEnabled;
    }

    public boolean showSlotBadges() {
        return showSlotBadges;
    }

    public void setShowSlotBadges(boolean showSlotBadges) {
        this.showSlotBadges = showSlotBadges;
    }

    public int dividerWidthPx() {
        return dividerWidthPx;
    }

    public void setDividerWidthPx(int dividerWidthPx) {
        this.dividerWidthPx = Math.max(0, Math.min(16, dividerWidthPx));
    }

    public int dividerColorArgb() {
        return dividerColorArgb;
    }

    public int maxPlayers() {
        return maxPlayers;
    }
}

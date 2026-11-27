package dev.tandemcraft.session;

import java.util.ArrayList;
import java.util.List;

/**
 * Computes physical-pixel viewport rectangles for 1..4 local players inside a single output surface.
 */
public enum SplitLayoutMode {
    AUTO("tandemcraft.layout.auto"),
    VERTICAL("tandemcraft.layout.vertical"),
    HORIZONTAL("tandemcraft.layout.horizontal"),
    GRID_2X2("tandemcraft.layout.grid");

    private final String translationKey;

    SplitLayoutMode(String translationKey) {
        this.translationKey = translationKey;
    }

    public String translationKey() {
        return translationKey;
    }

    /**
     * Computes viewport rectangles for {@code playerCount} players inside a framebuffer of
     * {@code totalWidth x totalHeight} with {@code dividerPx} gap between adjacent viewports.
     */
    public List<ViewportRect> computeViewports(int playerCount, int totalWidth, int totalHeight, int dividerPx) {
        int clampedCount = Math.max(1, Math.min(4, playerCount));
        int w = Math.max(1, totalWidth);
        int h = Math.max(1, totalHeight);
        int div = Math.max(0, dividerPx);

        if (clampedCount == 1) {
            return List.of(new ViewportRect(0, 0, w, h));
        }

        SplitLayoutMode resolved = this == AUTO ? resolveAuto(clampedCount, w, h) : this;
        List<ViewportRect> rects = new ArrayList<>(clampedCount);

        switch (resolved) {
            case VERTICAL -> {
                if (clampedCount == 2) {
                    int leftW = Math.max(1, (w - div) / 2);
                    int rightW = Math.max(1, w - leftW - div);
                    rects.add(new ViewportRect(0, 0, leftW, h));
                    rects.add(new ViewportRect(leftW + div, 0, rightW, h));
                } else {
                    int totalDiv = div * (clampedCount - 1);
                    int colW = Math.max(1, (w - totalDiv) / clampedCount);
                    for (int i = 0; i < clampedCount; i++) {
                        int x = i * (colW + div);
                        int width = (i == clampedCount - 1) ? Math.max(1, w - x) : colW;
                        rects.add(new ViewportRect(x, 0, width, h));
                    }
                }
            }
            case HORIZONTAL -> {
                if (clampedCount == 2) {
                    int topH = Math.max(1, (h - div) / 2);
                    int bottomH = Math.max(1, h - topH - div);
                    rects.add(new ViewportRect(0, 0, w, topH));
                    rects.add(new ViewportRect(0, topH + div, w, bottomH));
                } else {
                    int totalDiv = div * (clampedCount - 1);
                    int rowH = Math.max(1, (h - totalDiv) / clampedCount);
                    for (int i = 0; i < clampedCount; i++) {
                        int y = i * (rowH + div);
                        int height = (i == clampedCount - 1) ? Math.max(1, h - y) : rowH;
                        rects.add(new ViewportRect(0, y, w, height));
                    }
                }
            }
            case GRID_2X2, AUTO -> {
                int leftW = Math.max(1, (w - div) / 2);
                int rightW = Math.max(1, w - leftW - div);
                int topH = Math.max(1, (h - div) / 2);
                int bottomH = Math.max(1, h - topH - div);

                if (clampedCount == 2) {
                    rects.add(new ViewportRect(0, 0, leftW, h));
                    rects.add(new ViewportRect(leftW + div, 0, rightW, h));
                } else if (clampedCount == 3) {
                    // Console-style 3-player layout: P1 full top row, P2 & P3 split bottom row
                    rects.add(new ViewportRect(0, 0, w, topH));
                    rects.add(new ViewportRect(0, topH + div, leftW, bottomH));
                    rects.add(new ViewportRect(leftW + div, topH + div, rightW, bottomH));
                } else {
                    rects.add(new ViewportRect(0, 0, leftW, topH));
                    rects.add(new ViewportRect(leftW + div, 0, rightW, topH));
                    rects.add(new ViewportRect(0, topH + div, leftW, bottomH));
                    rects.add(new ViewportRect(leftW + div, topH + div, rightW, bottomH));
                }
            }
        }
        return rects;
    }

    private static SplitLayoutMode resolveAuto(int playerCount, int width, int height) {
        if (playerCount == 2) {
            // Side-by-side on ultrawide/widescreen, top-and-bottom on tall/portrait displays
            return width >= height ? VERTICAL : HORIZONTAL;
        }
        return GRID_2X2;
    }
}

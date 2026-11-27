package dev.tandemcraft.session;

/**
 * Physical pixel rectangle (top-left origin, matching screen/GUI coordinates) for a player viewport.
 */
public record ViewportRect(int x, int y, int width, int height) {
    public static final ViewportRect EMPTY = new ViewportRect(0, 0, 1, 1);

    public ViewportRect {
        width = Math.max(1, width);
        height = Math.max(1, height);
    }

    /**
     * Converts top-left Y coordinate to OpenGL bottom-left Y coordinate for glViewport/blit.
     */
    public int glY(int totalFramebufferHeight) {
        return Math.max(0, totalFramebufferHeight - (y + height));
    }

    public boolean contains(double px, double py) {
        return px >= x && px < (x + width) && py >= y && py < (y + height);
    }

    public float aspectRatio() {
        return (float) width / (float) height;
    }
}

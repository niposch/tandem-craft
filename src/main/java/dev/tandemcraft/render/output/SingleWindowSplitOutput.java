package dev.tandemcraft.render.output;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.tandemcraft.TandemConfig;
import dev.tandemcraft.session.PlayerSlot;
import dev.tandemcraft.session.ViewportRect;
import org.lwjgl.opengl.GL30;

import java.util.List;

/**
 * Single-window split-screen compositor.
 * Clears the main framebuffer with the configured divider color, then blits each player's
 * offscreen {@link RenderTarget} into its assigned {@link ViewportRect}.
 */
public final class SingleWindowSplitOutput implements RenderOutput {
    @Override
    public String id() {
        return "single_window_split";
    }

    @Override
    public void beginFrame(RenderTarget mainTarget, int totalWidth, int totalHeight) {
        mainTarget.bindWrite(true);
        int argb = TandemConfig.get().dividerColorArgb();
        float r = ((argb >> 16) & 0xFF) / 255.0f;
        float g = ((argb >> 8) & 0xFF) / 255.0f;
        float b = (argb & 0xFF) / 255.0f;
        RenderSystem.clearDepth(1.0);
        RenderSystem.clearColor(r, g, b, 1.0f);
        RenderSystem.clear(GL30.GL_COLOR_BUFFER_BIT | GL30.GL_DEPTH_BUFFER_BIT, false);
    }

    @Override
    public void presentViewport(PlayerSlot slot, RenderTarget slotTarget, RenderTarget mainTarget, int totalWidth, int totalHeight) {
        ViewportRect rect = slot.viewportRect();
        int dstX0 = rect.x();
        int dstY0 = rect.glY(totalHeight);
        int dstX1 = dstX0 + rect.width();
        int dstY1 = dstY0 + rect.height();

        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, slotTarget.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, mainTarget.frameBufferId);
        GlStateManager._glBlitFrameBuffer(
                0, 0, slotTarget.width, slotTarget.height,
                dstX0, dstY0, dstX1, dstY1,
                GL30.GL_COLOR_BUFFER_BIT,
                GL30.GL_LINEAR
        );
    }

    @Override
    public void endFrame(List<PlayerSlot> renderedSlots, RenderTarget mainTarget, int totalWidth, int totalHeight) {
        mainTarget.bindWrite(true);
        GlStateManager._viewport(0, 0, totalWidth, totalHeight);
    }
}

package dev.tandemcraft.render.output;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.tandemcraft.session.PlayerSlot;

import java.util.List;

/**
 * Pluggable viewport presentation output.
 * Milestone 1 implements {@link SingleWindowSplitOutput};
 * Milestone 3 will add {@code MultiMonitorBlitOutput} using shared-context GLFW windows.
 */
public interface RenderOutput {
    String id();

    void beginFrame(RenderTarget mainTarget, int totalWidth, int totalHeight);

    void presentViewport(PlayerSlot slot, RenderTarget slotTarget, RenderTarget mainTarget, int totalWidth, int totalHeight);

    void endFrame(List<PlayerSlot> renderedSlots, RenderTarget mainTarget, int totalWidth, int totalHeight);

    default void dispose() {}
}

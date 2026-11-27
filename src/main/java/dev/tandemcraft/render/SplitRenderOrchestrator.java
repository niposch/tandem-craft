package dev.tandemcraft.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import dev.tandemcraft.TandemConfig;
import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.input.ControlifyBridge;
import dev.tandemcraft.mixin.accessor.MinecraftAccessor;
import dev.tandemcraft.render.backend.RendererRegistry;
import dev.tandemcraft.render.output.RenderOutput;
import dev.tandemcraft.render.output.SingleWindowSplitOutput;
import dev.tandemcraft.session.ConnectionState;
import dev.tandemcraft.session.PlayerSlot;
import dev.tandemcraft.session.SplitSessionManager;
import dev.tandemcraft.session.ViewportRect;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Orchestrates multi-viewport rendering when split-screen is active:
 * 1. Computes current viewport layout via {@link SplitSessionManager}.
 * 2. Renders each active player's world, HUD, and active Screen into a dedicated offscreen FBO
 *    with scoped {@link ContextManager} + {@link dev.tandemcraft.context.ViewportOverride}.
 * 3. Composites all viewports via the active {@link RenderOutput}.
 */
public final class SplitRenderOrchestrator {
    private static final Logger LOGGER = LoggerFactory.getLogger("TandemCraft/RenderOrch");
    private static final SplitRenderOrchestrator INSTANCE = new SplitRenderOrchestrator();

    private RenderOutput renderOutput = new SingleWindowSplitOutput();
    private boolean renderingSplitFrame = false;
    private PlayerSlot activeRenderingSlot = null;
    private int lastGameRendererWidth = -1;
    private int lastGameRendererHeight = -1;
    private int renderErrorCount = 0;
    private long splitFramesRendered = 0;

    public int renderErrorCount() {
        return renderErrorCount;
    }

    public long splitFramesRendered() {
        return splitFramesRendered;
    }

    public int lastGameRendererWidth() {
        return lastGameRendererWidth;
    }

    public int lastGameRendererHeight() {
        return lastGameRendererHeight;
    }

    public void resetDiagnostics() {
        renderErrorCount = 0;
        splitFramesRendered = 0;
    }

    private SplitRenderOrchestrator() {}

    public static SplitRenderOrchestrator get() {
        return INSTANCE;
    }

    public RenderOutput renderOutput() {
        return renderOutput;
    }

    public void setRenderOutput(RenderOutput renderOutput) {
        if (this.renderOutput != null) {
            this.renderOutput.dispose();
        }
        this.renderOutput = renderOutput;
    }

    public boolean isRenderingSplitFrame() {
        return renderingSplitFrame;
    }

    public PlayerSlot activeRenderingSlot() {
        return activeRenderingSlot;
    }

    /**
     * Renders all active split-screen player viewports and composites them onto the main framebuffer.
     *
     * @return true if split-screen rendering handled this frame; false to let vanilla render normally.
     */
    public boolean renderSplitFrame(Minecraft minecraft, DeltaTracker deltaTracker, boolean renderLevel) {
        SplitSessionManager sessionManager = SplitSessionManager.get();
        if (!sessionManager.isSplitScreenActive()) {
            int fullW = minecraft.getWindow().getWidth();
            int fullH = minecraft.getWindow().getHeight();
            if (lastGameRendererWidth != -1 && (lastGameRendererWidth != fullW || lastGameRendererHeight != fullH)) {
                minecraft.gameRenderer.resize(fullW, fullH);
                lastGameRendererWidth = -1;
                lastGameRendererHeight = -1;
            }
            return false;
        }

        RenderTarget mainTarget = minecraft.getMainRenderTarget();
        int totalWidth = minecraft.getWindow().getWidth();
        int totalHeight = minecraft.getWindow().getHeight();
        sessionManager.recomputeLayout(totalWidth, totalHeight);

        List<PlayerSlot> slots = sessionManager.renderableSlots();
        if (slots.size() <= 1) {
            return false;
        }

        MinecraftAccessor mcAccessor = (MinecraftAccessor) minecraft;
        renderingSplitFrame = true;
        try {
            // 1. Render every active player into their dedicated offscreen RenderTarget
            for (PlayerSlot slot : slots) {
                ViewportRect rect = slot.viewportRect();
                boolean resized = slot.context().renderTarget() == null
                        || slot.context().renderTarget().width != rect.width()
                        || slot.context().renderTarget().height != rect.height();
                slot.context().ensureRenderTarget(rect.width(), rect.height());
                RenderTarget slotTarget = slot.context().renderTarget();
                if (slotTarget == null) continue;

                activeRenderingSlot = slot;
                try (ContextManager.Scope ignored = ContextManager.push(slot, true)) {
                    mcAccessor.tandem$setMainRenderTarget(slotTarget);
                    // Keep GameRenderer's internal PostChains (including PauseScreen blurEffect!)
                    // sized to this viewport so blur passes never stretch 2x horizontally.
                    if (lastGameRendererWidth != rect.width() || lastGameRendererHeight != rect.height()) {
                        minecraft.gameRenderer.resize(rect.width(), rect.height());
                        lastGameRendererWidth = rect.width();
                        lastGameRendererHeight = rect.height();
                    } else if (resized && minecraft.levelRenderer != null) {
                        minecraft.levelRenderer.resize(rect.width(), rect.height());
                    }

                    // Keep any open Screen sized to this slot's split GUI dimensions so inventories
                    // and pause menus center cleanly inside their own pane.
                    int guiW = minecraft.getWindow().getGuiScaledWidth();
                    int guiH = minecraft.getWindow().getGuiScaledHeight();
                    if (minecraft.screen != null && (minecraft.screen.width != guiW || minecraft.screen.height != guiH)) {
                        minecraft.screen.resize(minecraft, guiW, guiH);
                    }

                    slotTarget.bindWrite(true);
                    RenderSystem.viewport(0, 0, slotTarget.width, slotTarget.height);
                    RenderSystem.clearColor(0.06f, 0.07f, 0.10f, 1.0f);
                    RenderSystem.clear(16640, Minecraft.ON_OSX);

                    if (slot.connectionState() == ConnectionState.CONNECTING || !slot.isInWorld()) {
                        renderConnectingPlaceholder(minecraft, slot);
                    } else {
                        RendererRegistry.get().notifyBeforeViewportWorldRender(slot, deltaTracker);
                        minecraft.gameRenderer.render(deltaTracker, renderLevel);
                        RendererRegistry.get().notifyAfterViewportWorldRender(slot, deltaTracker);

                        // Re-bind slot FBO & viewport cleanly after GameRenderer/blur passes before overlays
                        slotTarget.bindWrite(true);
                        RenderSystem.viewport(0, 0, slotTarget.width, slotTarget.height);
                        if (TandemConfig.get().showSlotBadges()) {
                            renderSlotBadge(minecraft, slot);
                        }
                        renderControlifyOverlays(minecraft, slot, deltaTracker);
                    }
                } catch (Throwable t) {
                    renderErrorCount++;
                    LOGGER.error("Error rendering viewport for player slot {}", slot.playerNumber(), t);
                } finally {
                    mcAccessor.tandem$setMainRenderTarget(mainTarget);
                    activeRenderingSlot = null;
                }
            }

            // 2. Composite all viewports onto the main framebuffer via the pluggable RenderOutput
            renderOutput.beginFrame(mainTarget, totalWidth, totalHeight);
            for (PlayerSlot slot : slots) {
                RenderTarget slotTarget = slot.context().renderTarget();
                if (slotTarget != null) {
                    renderOutput.presentViewport(slot, slotTarget, mainTarget, totalWidth, totalHeight);
                }
            }
            renderOutput.endFrame(slots, mainTarget, totalWidth, totalHeight);
            splitFramesRendered++;
            return true;
        } finally {
            mcAccessor.tandem$setMainRenderTarget(mainTarget);
            mainTarget.bindWrite(true);
            activeRenderingSlot = null;
            renderingSplitFrame = false;
        }
    }

    private void withGuiOrtho(Minecraft minecraft, Runnable drawAction) {
        int guiW = minecraft.getWindow().getGuiScaledWidth();
        int guiH = minecraft.getWindow().getGuiScaledHeight();
        Matrix4f ortho = new Matrix4f().setOrtho(0.0f, guiW, guiH, 0.0f, 1000.0f, 21000.0f);
        RenderSystem.setProjectionMatrix(ortho, VertexSorting.ORTHOGRAPHIC_Z);
        Matrix4fStack mvStack = RenderSystem.getModelViewStack();
        mvStack.pushMatrix();
        mvStack.identity();
        mvStack.translate(0.0f, 0.0f, -11000.0f);
        RenderSystem.applyModelViewMatrix();
        try {
            drawAction.run();
        } finally {
            mvStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    private void renderConnectingPlaceholder(Minecraft minecraft, PlayerSlot slot) {
        withGuiOrtho(minecraft, () -> {
            GuiGraphics graphics = new GuiGraphics(minecraft, minecraft.renderBuffers().bufferSource());
            int w = minecraft.getWindow().getGuiScaledWidth();
            int h = minecraft.getWindow().getGuiScaledHeight();
            graphics.fill(0, 0, w, h, 0xFF131720);
            Component title = Component.literal("P" + slot.playerNumber() + " - " + slot.displayName());
            Component sub = Component.translatable(slot.connectionState().translationKey());
            graphics.drawCenteredString(minecraft.font, title, w / 2, h / 2 - 12, 0xFFFFFFFF);
            graphics.drawCenteredString(minecraft.font, sub, w / 2, h / 2 + 4, 0xFF9FB4CC);
            graphics.flush();
        });
    }

    private void renderSlotBadge(Minecraft minecraft, PlayerSlot slot) {
        withGuiOrtho(minecraft, () -> {
            GuiGraphics graphics = new GuiGraphics(minecraft, minecraft.renderBuffers().bufferSource());
            String label = "P" + slot.playerNumber() + " - " + slot.displayName();
            int textWidth = minecraft.font.width(label);
            graphics.fill(4, 4, 10 + textWidth, 16, 0x8810141B);
            graphics.drawString(minecraft.font, label, 7, 6, 0xFFE6EDF7, true);
            graphics.flush();
        });
    }

    private void renderControlifyOverlays(Minecraft minecraft, PlayerSlot slot, DeltaTracker deltaTracker) {
        Object controlifySession = slot.context().controlifySession();
        if (controlifySession == null || slot.isPrimary()) return;

        withGuiOrtho(minecraft, () -> {
            GuiGraphics graphics = new GuiGraphics(minecraft, minecraft.renderBuffers().bufferSource());
            float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
            if (minecraft.screen != null) {
                ControlifyBridge.renderSessionScreenOverlay(controlifySession, graphics, 0, 0, partialTick);
            } else {
                ControlifyBridge.renderSessionHudGuide(controlifySession, graphics, partialTick);
            }
            graphics.flush();
        });
    }
}

package dev.tandemcraft.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexSorting;
import dev.tandemcraft.TandemConfig;
import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.input.ControlifyBridge;
import dev.tandemcraft.input.InputRouter;
import dev.tandemcraft.mixin.accessor.LevelRendererAccessor;
import dev.tandemcraft.mixin.accessor.MinecraftAccessor;
import dev.tandemcraft.mixin.accessor.PostChainAccessor;
import dev.tandemcraft.ui.DropInOverlay;
import dev.tandemcraft.render.backend.RendererRegistry;
import dev.tandemcraft.render.output.RenderOutput;
import dev.tandemcraft.render.output.SingleWindowSplitOutput;
import dev.tandemcraft.session.ConnectionState;
import dev.tandemcraft.session.PlayerSlot;
import dev.tandemcraft.session.SplitSessionManager;
import dev.tandemcraft.session.ViewportRect;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Orchestrates multi-viewport rendering when split-screen is active:
 * 1. Computes current viewport layout via {@link SplitSessionManager}.
 * 2. Renders each active player's world, HUD, and active Screen into a dedicated offscreen FBO
 *    using that player's isolated {@link net.minecraft.client.renderer.GameRenderer},
 *    {@link net.minecraft.client.renderer.LevelRenderer}, and {@link dev.tandemcraft.context.ViewportOverride}.
 * 3. Composites all viewports via the active {@link RenderOutput}.
 */
public final class SplitRenderOrchestrator {
    private static final Logger LOGGER = LoggerFactory.getLogger("TandemCraft/RenderOrch");
    private static final SplitRenderOrchestrator INSTANCE = new SplitRenderOrchestrator();
    private static final @Nullable Field MATRIX_STACK_CURR_FIELD = findMatrixStackCurrField();

    private RenderOutput renderOutput = new SingleWindowSplitOutput();
    private boolean renderingSplitFrame = false;
    private PlayerSlot activeRenderingSlot = null;
    private int lastPrimaryGameRendererWidth = -1;
    private int lastPrimaryGameRendererHeight = -1;
    private int fullWindowWidth = -1;
    private int fullWindowHeight = -1;
    private int lastPostRenderViewportWidth = -1;
    private int lastPostRenderViewportHeight = -1;
    private int renderErrorCount = 0;
    private int matrixStackLeaksRecovered = 0;
    private long splitFramesRendered = 0;
    private volatile @Nullable Path pendingFrameCapturePath = null;
    private volatile boolean pendingSlotCaptures = false;

    private SplitRenderOrchestrator() {}

    private static @Nullable Field findMatrixStackCurrField() {
        try {
            Field f = Matrix4fStack.class.getDeclaredField("curr");
            f.setAccessible(true);
            return f;
        } catch (Throwable t) {
            return null;
        }
    }

    private static int getMatrixStackDepth(Matrix4fStack stack) {
        if (MATRIX_STACK_CURR_FIELD == null) return -1;
        try {
            return MATRIX_STACK_CURR_FIELD.getInt(stack);
        } catch (Throwable t) {
            return -1;
        }
    }

    private static int restoreMatrixStack(Matrix4fStack stack, int savedDepth, Matrix4f savedTop, boolean forceClearFallback) {
        int leaked = 0;
        int currentDepth = getMatrixStackDepth(stack);
        if (currentDepth >= 0 && savedDepth >= 0) {
            if (currentDepth > savedDepth) {
                leaked = currentDepth - savedDepth;
                while (getMatrixStackDepth(stack) > savedDepth) {
                    stack.popMatrix();
                }
                stack.set(savedTop);
                RenderSystem.applyModelViewMatrix();
            } else if (forceClearFallback) {
                stack.set(savedTop);
                RenderSystem.applyModelViewMatrix();
            }
        } else if (forceClearFallback) {
            stack.clear();
            stack.set(savedTop);
            RenderSystem.applyModelViewMatrix();
            leaked = 1;
        }
        return leaked;
    }

    /**
     * Ensures {@link LevelRenderer}'s entity-outline and (when Fabulous graphics is enabled)
     * transparency {@link PostChain}s are initialized, bound to {@code activeTarget}, and sized to match.
     * Prevents secondary viewports from throwing {@link NullPointerException} on
     * {@code LevelRenderer.entityTarget()} whenever glowing entities or outline batches are rendered.
     */
    private static void ensureLevelRendererPostChains(Minecraft minecraft, @Nullable RenderTarget activeTarget) {
        LevelRenderer lr = minecraft.levelRenderer;
        if (lr == null || activeTarget == null) {
            return;
        }
        LevelRendererAccessor lra = (LevelRendererAccessor) lr;

        PostChain outlineChain = lra.tandem$getEntityEffect();
        RenderTarget entityTarget = lr.entityTarget();
        if (outlineChain == null
                || entityTarget == null
                || ((PostChainAccessor) outlineChain).tandem$getScreenTarget() != activeTarget) {
            lr.initOutline();
            outlineChain = lra.tandem$getEntityEffect();
        }
        if (outlineChain != null) {
            PostChainAccessor oa = (PostChainAccessor) outlineChain;
            if (oa.tandem$getScreenWidth() != activeTarget.width || oa.tandem$getScreenHeight() != activeTarget.height) {
                outlineChain.resize(activeTarget.width, activeTarget.height);
            }
        }

        if (Minecraft.useShaderTransparency()) {
            PostChain transChain = lra.tandem$getTransparencyChain();
            if (transChain == null
                    || ((PostChainAccessor) transChain).tandem$getScreenTarget() != activeTarget) {
                lra.tandem$invokeInitTransparency();
                transChain = lra.tandem$getTransparencyChain();
            }
            if (transChain != null) {
                PostChainAccessor ta = (PostChainAccessor) transChain;
                if (ta.tandem$getScreenWidth() != activeTarget.width || ta.tandem$getScreenHeight() != activeTarget.height) {
                    transChain.resize(activeTarget.width, activeTarget.height);
                }
            }
        }
    }

    public void requestFrameCapture(Path outputPngPath, boolean alsoCaptureSlots) {
        this.pendingSlotCaptures = alsoCaptureSlots;
        this.pendingFrameCapturePath = outputPngPath;
    }

    public boolean hasPendingFrameCapture() {
        return this.pendingFrameCapturePath != null;
    }

    public static SplitRenderOrchestrator get() {
        return INSTANCE;
    }

    public int renderErrorCount() { return renderErrorCount; }
    public int matrixStackLeaksRecovered() { return matrixStackLeaksRecovered; }
    public long splitFramesRendered() { return splitFramesRendered; }
    public int lastPostRenderViewportWidth() { return lastPostRenderViewportWidth; }
    public int lastPostRenderViewportHeight() { return lastPostRenderViewportHeight; }
    public int fullWindowWidth() { return fullWindowWidth; }
    public int fullWindowHeight() { return fullWindowHeight; }

    public void resetDiagnostics() {
        renderErrorCount = 0;
        matrixStackLeaksRecovered = 0;
        splitFramesRendered = 0;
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
     * Restores Primary's {@link net.minecraft.client.renderer.GameRenderer}, OpenGL viewport,
     * and any open {@link net.minecraft.client.gui.screens.Screen} back to full-window dimensions
     * whenever split-screen ends (disconnecting to TitleScreen or hot-leaving down to 1 player).
     */
    public void restorePrimaryFullViewport(Minecraft minecraft) {
        if (minecraft == null || minecraft.getWindow() == null) {
            return;
        }
        int fullW = minecraft.getWindow().getWidth();
        int fullH = minecraft.getWindow().getHeight();
        if (lastPrimaryGameRendererWidth != -1
                && (lastPrimaryGameRendererWidth != fullW || lastPrimaryGameRendererHeight != fullH)) {
            minecraft.gameRenderer.resize(fullW, fullH);
            ensureLevelRendererPostChains(minecraft, minecraft.getMainRenderTarget());
            RenderSystem.viewport(0, 0, fullW, fullH);
            lastPrimaryGameRendererWidth = -1;
            lastPrimaryGameRendererHeight = -1;
        }
        if (minecraft.screen != null) {
            int fullGuiW = minecraft.getWindow().getGuiScaledWidth();
            int fullGuiH = minecraft.getWindow().getGuiScaledHeight();
            if (minecraft.screen.width != fullGuiW || minecraft.screen.height != fullGuiH) {
                minecraft.screen.resize(minecraft, fullGuiW, fullGuiH);
            }
        }
    }

    /**
     * Renders all active split-screen player viewports and composites them onto the main framebuffer.
     *
     * @return true if split-screen rendering handled this frame; false to let vanilla render normally.
     */
    public boolean renderSplitFrame(Minecraft minecraft, DeltaTracker deltaTracker, boolean renderLevel) {
        SplitSessionManager sessionManager = SplitSessionManager.get();
        if (!sessionManager.isSplitScreenActive()) {
            restorePrimaryFullViewport(minecraft);
            return false;
        }

        RenderTarget mainTarget = minecraft.getMainRenderTarget();
        int totalWidth = minecraft.getWindow().getWidth();
        int totalHeight = minecraft.getWindow().getHeight();
        this.fullWindowWidth = totalWidth;
        this.fullWindowHeight = totalHeight;
        sessionManager.recomputeLayout(totalWidth, totalHeight);

        List<PlayerSlot> slots = sessionManager.renderableSlots();
        if (slots.size() <= 1) {
            return false;
        }

        MinecraftAccessor mcAccessor = (MinecraftAccessor) minecraft;
        renderingSplitFrame = true;
        int[] glViewportBuf = new int[4];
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
                Matrix4fStack mvStack = RenderSystem.getModelViewStack();
                int savedMvDepth = getMatrixStackDepth(mvStack);
                Matrix4f savedMvTop = new Matrix4f(mvStack);
                try (ContextManager.Scope ignored = ContextManager.push(slot, true)) {
                    mcAccessor.tandem$setMainRenderTarget(slotTarget);

                    if (slot.isPrimary()) {
                        if (resized || lastPrimaryGameRendererWidth != rect.width() || lastPrimaryGameRendererHeight != rect.height()) {
                            minecraft.gameRenderer.resize(rect.width(), rect.height());
                            lastPrimaryGameRendererWidth = rect.width();
                            lastPrimaryGameRendererHeight = rect.height();
                        }
                    } else if (resized) {
                        minecraft.gameRenderer.resize(rect.width(), rect.height());
                    }

                    // Ensure per-player LevelRenderer entity-outline & transparency PostChains are
                    // initialized and bound to this slot's offscreen RenderTarget at slot dimensions.
                    ensureLevelRendererPostChains(minecraft, slotTarget);

                    // Keep any open Screen sized to this slot's split GUI dimensions so inventories
                    // and pause menus center cleanly inside their own pane.
                    int guiW = minecraft.getWindow().getGuiScaledWidth();
                    int guiH = minecraft.getWindow().getGuiScaledHeight();
                    if (minecraft.screen != null && (minecraft.screen.width != guiW || minecraft.screen.height != guiH)) {
                        minecraft.screen.resize(minecraft, guiW, guiH);
                    }

                    slotTarget.bindWrite(true);
                    RenderSystem.viewport(0, 0, slotTarget.width, slotTarget.height);
                    RenderSystem.clearDepth(1.0);
                    RenderSystem.clearColor(0.06f, 0.07f, 0.10f, 1.0f);
                    RenderSystem.clear(16640, Minecraft.ON_OSX);

                    if (slot.connectionState() == ConnectionState.CONNECTING || !slot.isInWorld()) {
                        renderConnectingPlaceholder(minecraft, slot);
                    } else {
                        RendererRegistry.get().notifyBeforeViewportWorldRender(slot, deltaTracker);
                        try {
                            minecraft.gameRenderer.render(deltaTracker, renderLevel);
                        } finally {
                            RendererRegistry.get().notifyAfterViewportWorldRender(slot, deltaTracker);
                        }

                        // Capture live GL_VIEWPORT right after GameRenderer.render() (including PauseScreen blur!)
                        // to verify blur passes never leak full-window viewport dimensions.
                        GL11.glGetIntegerv(GL11.GL_VIEWPORT, glViewportBuf);
                        lastPostRenderViewportWidth = glViewportBuf[2];
                        lastPostRenderViewportHeight = glViewportBuf[3];

                        slotTarget.bindWrite(true);
                        RenderSystem.viewport(0, 0, slotTarget.width, slotTarget.height);
                        BufferUploader.reset();
                        if (TandemConfig.get().showSlotBadges()) {
                            renderSlotBadge(minecraft, slot);
                        }
                    }
                } catch (Throwable t) {
                    renderErrorCount++;
                    int leaked = restoreMatrixStack(mvStack, savedMvDepth, savedMvTop, true);
                    if (leaked > 0) {
                        matrixStackLeaksRecovered += leaked;
                    }
                    RenderSystem.disableScissor();
                    RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
                    BufferUploader.reset();
                    LOGGER.error("Error rendering viewport for player slot {}", slot.playerNumber(), t);
                } finally {
                    int leakedAfter = restoreMatrixStack(mvStack, savedMvDepth, savedMvTop, false);
                    if (leakedAfter > 0) {
                        matrixStackLeaksRecovered += leakedAfter;
                        LOGGER.warn("Recovered {} leaked RenderSystem ModelViewStack push(es) after slot {} render",
                                leakedAfter, slot.playerNumber());
                    }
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
            if (InputRouter.get().activeDropInProgress() != null) {
                mainTarget.bindWrite(true);
                RenderSystem.viewport(0, 0, totalWidth, totalHeight);
                BufferUploader.reset();
                withGuiOrtho(minecraft, () -> {
                    GuiGraphics graphics = new GuiGraphics(minecraft, minecraft.renderBuffers().bufferSource());
                    DropInOverlay.render(graphics);
                    graphics.flush();
                });
            }
            splitFramesRendered++;

            Path capturePath = this.pendingFrameCapturePath;
            if (capturePath != null) {
                boolean captureSlots = this.pendingSlotCaptures;
                this.pendingFrameCapturePath = null;
                this.pendingSlotCaptures = false;
                writeRenderTargetPng(mainTarget, capturePath);
                if (captureSlots) {
                    String baseName = capturePath.getFileName().toString();
                    String stem = baseName.endsWith(".png") ? baseName.substring(0, baseName.length() - 4) : baseName;
                    for (PlayerSlot slot : slots) {
                        RenderTarget st = slot.context().renderTarget();
                        if (st != null) {
                            writeRenderTargetPng(st, capturePath.resolveSibling(stem + "_p" + slot.playerNumber() + ".png"));
                        }
                    }
                }
            }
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

    private static void writeRenderTargetPng(RenderTarget target, Path outPath) {
        try {
            if (outPath.getParent() != null) {
                Files.createDirectories(outPath.getParent());
            }
            try (NativeImage img = Screenshot.takeScreenshot(target)) {
                img.writeToFile(outPath);
                LOGGER.info("Captured split-screen frame ({}x{}) to {}", img.getWidth(), img.getHeight(), outPath.toAbsolutePath());
            }
        } catch (Throwable t) {
            LOGGER.warn("Failed to capture render target screenshot to {}", outPath, t);
        }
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
}

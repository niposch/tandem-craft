package dev.tandemcraft.context;

import dev.tandemcraft.input.ControlifyBridge;
import dev.tandemcraft.mixin.accessor.GameRendererAccessor;
import dev.tandemcraft.mixin.accessor.MinecraftAccessor;
import dev.tandemcraft.mixin.accessor.MouseHandlerAccessor;
import dev.tandemcraft.session.PlayerContext;
import dev.tandemcraft.session.PlayerSlot;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.network.Connection;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Stack-safe scoped context switcher for Minecraft's {@link Minecraft} singleton.
 * Entering a {@link PlayerSlot} swaps per-player client references, {@link net.minecraft.client.KeyMapping}
 * states, {@link ViewportOverride} dimensions, and Controlify's active player session.
 */
public final class ContextManager {
    private static final Deque<ActiveFrame> STACK = new ArrayDeque<>();

    private ContextManager() {}

    public static @Nullable PlayerSlot currentSlot() {
        ActiveFrame top = STACK.peek();
        return top != null ? top.slot() : null;
    }

    public static boolean isInSecondaryContext() {
        ActiveFrame top = STACK.peek();
        return top != null && !top.slot().isPrimary();
    }

    public static int depth() {
        return STACK.size();
    }

    /**
     * Pushes a player's context onto Minecraft's singleton fields, optionally applying
     * that player's split-screen viewport dimensions to {@link com.mojang.blaze3d.platform.Window}.
     */
    public static Scope push(PlayerSlot slot, boolean applyViewportOverride) {
        Minecraft minecraft = Minecraft.getInstance();
        MinecraftAccessor accessor = (MinecraftAccessor) minecraft;

        // If already inside another slot on the stack, sync its live mutations back first.
        ActiveFrame parent = STACK.peek();
        if (parent != null) {
            saveMinecraftIntoContext(minecraft, accessor, parent.slot().context());
        }

        MinecraftSnapshot previousSnapshot = captureSnapshot(minecraft, accessor);
        PlayerKeyState previousKeys = new PlayerKeyState();
        previousKeys.captureFromGlobal();

        ViewportOverride.Scope viewportScope = () -> {};
        if (applyViewportOverride && slot.viewportRect() != null) {
            double baseScale = minecraft.getWindow() != null ? minecraft.getWindow().getGuiScale() : 2.0;
            viewportScope = ViewportOverride.push(new ViewportOverride(slot.viewportRect(), baseScale, slot.guiScaleOverride()));
        }

        AutoCloseable controlifyScope = ControlifyBridge.pushSession(slot.context().controlifySession());

        if (!slot.isPrimary()) {
            applyContextToMinecraft(minecraft, accessor, slot);
            slot.context().keyState().applyToGlobal();
        }

        ActiveFrame frame = new ActiveFrame(slot, previousSnapshot, previousKeys, viewportScope, controlifyScope);
        STACK.push(frame);

        return () -> pop(frame);
    }

    public static Scope push(PlayerSlot slot) {
        return push(slot, true);
    }

    private static void pop(ActiveFrame expected) {
        if (STACK.isEmpty()) return;
        ActiveFrame frame = STACK.pop();

        Minecraft minecraft = Minecraft.getInstance();
        MinecraftAccessor accessor = (MinecraftAccessor) minecraft;

        // Persist any mutations made during this slot's tick/render/packet handling back into its PlayerContext.
        if (!frame.slot().isPrimary()) {
            saveMinecraftIntoContext(minecraft, accessor, frame.slot().context());
            frame.slot().context().keyState().captureFromGlobal();
        }

        // Restore previous Minecraft singleton state.
        restoreSnapshot(minecraft, accessor, frame.previousSnapshot());
        frame.previousKeys().applyToGlobal();

        try {
            frame.controlifyScope().close();
        } catch (Exception ignored) {}
        frame.viewportScope().close();
    }

    private static MinecraftSnapshot captureSnapshot(Minecraft mc, MinecraftAccessor acc) {
        GameRendererAccessor gr = mc.gameRenderer != null ? (GameRendererAccessor) mc.gameRenderer : null;
        MouseHandlerAccessor mh = mc.mouseHandler != null ? (MouseHandlerAccessor) mc.mouseHandler : null;
        return new MinecraftSnapshot(
                mc.getUser(),
                mc.player,
                mc.level,
                mc.gameMode,
                mc.cameraEntity,
                mc.hitResult,
                mc.crosshairPickEntity,
                mc.levelRenderer,
                mc.particleEngine,
                mc.gui,
                mc.screen,
                gr != null ? gr.tandem$getMainCamera() : null,
                gr != null ? gr.tandem$getItemInHandRenderer() : null,
                gr != null ? gr.tandem$getFov() : 1.0f,
                gr != null ? gr.tandem$getOldFov() : 1.0f,
                gr != null ? gr.tandem$getDarkenWorldAmount() : 0.0f,
                gr != null ? gr.tandem$getDarkenWorldAmountO() : 0.0f,
                gr != null ? gr.tandem$getConfusionAnimationTick() : 0,
                gr != null ? gr.tandem$getItemActivationItem() : null,
                gr != null ? gr.tandem$getItemActivationTicks() : 0,
                mh != null ? mh.tandem$getXpos() : 0.0,
                mh != null ? mh.tandem$getYpos() : 0.0,
                mh != null && mh.tandem$isMouseGrabbed(),
                mh != null ? mh.tandem$getAccumulatedDX() : 0.0,
                mh != null ? mh.tandem$getAccumulatedDY() : 0.0,
                acc.tandem$getPendingConnection(),
                acc.tandem$getMissTime(),
                acc.tandem$getRightClickDelay()
        );
    }

    private static void restoreSnapshot(Minecraft mc, MinecraftAccessor acc, MinecraftSnapshot snap) {
        if (snap.user() != null) {
            acc.tandem$setUser(snap.user());
        }
        mc.player = snap.player();
        mc.level = snap.level();
        mc.gameMode = snap.gameMode();
        mc.cameraEntity = snap.cameraEntity();
        mc.hitResult = snap.hitResult();
        mc.crosshairPickEntity = snap.crosshairPickEntity();
        acc.tandem$setLevelRenderer(snap.levelRenderer());
        acc.tandem$setParticleEngine(snap.particleEngine());
        acc.tandem$setGui(snap.gui());
        mc.screen = snap.screen();
        if (mc.gameRenderer != null) {
            GameRendererAccessor gr = (GameRendererAccessor) mc.gameRenderer;
            if (snap.mainCamera() != null) {
                gr.tandem$setMainCamera(snap.mainCamera());
            }
            if (snap.itemInHandRenderer() != null) {
                gr.tandem$setItemInHandRenderer(snap.itemInHandRenderer());
            }
            gr.tandem$setFov(snap.fov());
            gr.tandem$setOldFov(snap.oldFov());
            gr.tandem$setDarkenWorldAmount(snap.darkenWorldAmount());
            gr.tandem$setDarkenWorldAmountO(snap.darkenWorldAmountO());
            gr.tandem$setConfusionAnimationTick(snap.confusionAnimationTick());
            gr.tandem$setItemActivationItem(snap.itemActivationItem());
            gr.tandem$setItemActivationTicks(snap.itemActivationTicks());
        }
        if (mc.mouseHandler != null) {
            MouseHandlerAccessor mh = (MouseHandlerAccessor) mc.mouseHandler;
            mh.tandem$setXpos(snap.mouseX());
            mh.tandem$setYpos(snap.mouseY());
            mh.tandem$setMouseGrabbed(snap.mouseGrabbed());
            mh.tandem$setAccumulatedDX(snap.accumulatedDX());
            mh.tandem$setAccumulatedDY(snap.accumulatedDY());
        }
        acc.tandem$setPendingConnection(snap.pendingConnection());
        acc.tandem$setMissTime(snap.missTime());
        acc.tandem$setRightClickDelay(snap.rightClickDelay());
    }

    private static void applyContextToMinecraft(Minecraft mc, MinecraftAccessor acc, PlayerSlot slot) {
        PlayerContext ctx = slot.context();
        acc.tandem$setUser(slot.accountSession().toMinecraftUser());
        mc.player = ctx.player();
        mc.level = ctx.level();
        mc.gameMode = ctx.gameMode();
        mc.cameraEntity = ctx.cameraEntity() != null ? ctx.cameraEntity() : ctx.player();
        mc.hitResult = ctx.hitResult();
        mc.crosshairPickEntity = ctx.crosshairPickEntity();
        if (ctx.levelRenderer() != null) {
            acc.tandem$setLevelRenderer(ctx.levelRenderer());
        }
        if (ctx.particleEngine() != null) {
            acc.tandem$setParticleEngine(ctx.particleEngine());
        }
        if (ctx.gui() != null) {
            acc.tandem$setGui(ctx.gui());
        }
        mc.screen = ctx.screen();
        if (mc.gameRenderer != null) {
            GameRendererAccessor gr = (GameRendererAccessor) mc.gameRenderer;
            gr.tandem$setMainCamera(ctx.camera());
            if (ctx.itemInHandRenderer() != null) {
                gr.tandem$setItemInHandRenderer(ctx.itemInHandRenderer());
            }
            gr.tandem$setFov(ctx.fov());
            gr.tandem$setOldFov(ctx.oldFov());
            gr.tandem$setDarkenWorldAmount(ctx.darkenWorldAmount());
            gr.tandem$setDarkenWorldAmountO(ctx.darkenWorldAmountO());
            gr.tandem$setConfusionAnimationTick(ctx.confusionAnimationTick());
            gr.tandem$setItemActivationItem(ctx.itemActivationItem());
            gr.tandem$setItemActivationTicks(ctx.itemActivationTicks());
        }
        if (mc.mouseHandler != null) {
            MouseHandlerAccessor mh = (MouseHandlerAccessor) mc.mouseHandler;
            mh.tandem$setXpos(ctx.mouseX());
            mh.tandem$setYpos(ctx.mouseY());
            mh.tandem$setMouseGrabbed(ctx.mouseGrabbed());
            mh.tandem$setAccumulatedDX(ctx.accumulatedDX());
            mh.tandem$setAccumulatedDY(ctx.accumulatedDY());
        }
        acc.tandem$setPendingConnection(ctx.pendingConnection());
        acc.tandem$setMissTime(ctx.missTime());
        acc.tandem$setRightClickDelay(ctx.rightClickDelay());
    }

    private static void saveMinecraftIntoContext(Minecraft mc, MinecraftAccessor acc, PlayerContext ctx) {
        ctx.setPlayer(mc.player);
        if (mc.player != null && mc.player.connection != null) {
            ctx.setPacketListener(mc.player.connection);
        }
        ctx.setLevel(mc.level);
        ctx.setGameMode(mc.gameMode);
        ctx.setCameraEntity(mc.cameraEntity);
        ctx.setHitResult(mc.hitResult);
        ctx.setCrosshairPickEntity(mc.crosshairPickEntity);
        if (mc.levelRenderer != null) {
            ctx.setLevelRenderer(mc.levelRenderer);
        }
        if (mc.gui != null) {
            ctx.setGui(mc.gui);
        }
        ctx.setScreen(mc.screen);
        if (mc.gameRenderer != null) {
            GameRendererAccessor gr = (GameRendererAccessor) mc.gameRenderer;
            ctx.setFov(gr.tandem$getFov());
            ctx.setOldFov(gr.tandem$getOldFov());
            ctx.setDarkenWorldAmount(gr.tandem$getDarkenWorldAmount());
            ctx.setDarkenWorldAmountO(gr.tandem$getDarkenWorldAmountO());
            ctx.setConfusionAnimationTick(gr.tandem$getConfusionAnimationTick());
            ctx.setItemActivationItem(gr.tandem$getItemActivationItem());
            ctx.setItemActivationTicks(gr.tandem$getItemActivationTicks());
        }
        if (mc.mouseHandler != null) {
            MouseHandlerAccessor mh = (MouseHandlerAccessor) mc.mouseHandler;
            ctx.setMouseX(mh.tandem$getXpos());
            ctx.setMouseY(mh.tandem$getYpos());
            ctx.setMouseGrabbed(mh.tandem$isMouseGrabbed());
            ctx.setAccumulatedDX(mh.tandem$getAccumulatedDX());
            ctx.setAccumulatedDY(mh.tandem$getAccumulatedDY());
        }
        ctx.setPendingConnection(acc.tandem$getPendingConnection());
        ctx.setMissTime(acc.tandem$getMissTime());
        ctx.setRightClickDelay(acc.tandem$getRightClickDelay());
    }

    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }

    private record ActiveFrame(
            PlayerSlot slot,
            MinecraftSnapshot previousSnapshot,
            PlayerKeyState previousKeys,
            ViewportOverride.Scope viewportScope,
            AutoCloseable controlifyScope
    ) {}

    private record MinecraftSnapshot(
            @Nullable User user,
            @Nullable LocalPlayer player,
            @Nullable ClientLevel level,
            @Nullable MultiPlayerGameMode gameMode,
            @Nullable Entity cameraEntity,
            @Nullable HitResult hitResult,
            @Nullable Entity crosshairPickEntity,
            @Nullable LevelRenderer levelRenderer,
            @Nullable ParticleEngine particleEngine,
            @Nullable Gui gui,
            @Nullable Screen screen,
            @Nullable Camera mainCamera,
            @Nullable ItemInHandRenderer itemInHandRenderer,
            float fov,
            float oldFov,
            float darkenWorldAmount,
            float darkenWorldAmountO,
            int confusionAnimationTick,
            @Nullable ItemStack itemActivationItem,
            int itemActivationTicks,
            double mouseX,
            double mouseY,
            boolean mouseGrabbed,
            double accumulatedDX,
            double accumulatedDY,
            @Nullable Connection pendingConnection,
            int missTime,
            int rightClickDelay
    ) {}
}

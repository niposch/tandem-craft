package dev.tandemcraft.context;

import dev.tandemcraft.input.ControlifyBridge;
import dev.tandemcraft.mixin.accessor.MinecraftAccessor;
import dev.tandemcraft.session.PlayerContext;
import dev.tandemcraft.session.PlayerSlot;
import net.minecraft.client.CameraType;
import net.minecraft.client.InputType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.User;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.network.Connection;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Stack-safe scoped context switcher for Minecraft's {@link Minecraft} singleton.
 * Entering a {@link PlayerSlot} swaps whole per-player engines ({@link GameRenderer},
 * {@link LevelRenderer}, {@link MouseHandler}, {@link Gui}), per-player {@link net.minecraft.client.Options}
 * flags ({@code cameraType}, {@code hideGui}, {@code smoothCamera}), {@link net.minecraft.client.KeyMapping}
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
     * Returns Primary's live {@link LocalPlayer} even when called while inside a secondary
     * player's context scope (reading the root snapshot captured before the first context swap).
     */
    public static @Nullable LocalPlayer primaryPlayer() {
        ActiveFrame root = STACK.peekLast();
        if (root != null) {
            return root.previousSnapshot().player();
        }
        Minecraft mc = Minecraft.getInstance();
        return mc != null ? mc.player : null;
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
        return new MinecraftSnapshot(
                mc.getUser(),
                mc.player,
                mc.level,
                mc.gameMode,
                mc.cameraEntity,
                mc.hitResult,
                mc.crosshairPickEntity,
                mc.gameRenderer,
                mc.levelRenderer,
                mc.particleEngine,
                mc.gui,
                mc.getToasts(),
                mc.mouseHandler,
                mc.screen,
                mc.options != null ? mc.options.getCameraType() : CameraType.FIRST_PERSON,
                mc.options != null && mc.options.hideGui,
                mc.options != null && mc.options.smoothCamera,
                acc.tandem$getLastInputType(),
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
        if (snap.gameRenderer() != null) {
            acc.tandem$setGameRenderer(snap.gameRenderer());
        }
        acc.tandem$setLevelRenderer(snap.levelRenderer());
        acc.tandem$setParticleEngine(snap.particleEngine());
        acc.tandem$setGui(snap.gui());
        if (snap.toast() != null) {
            acc.tandem$setToast(snap.toast());
        }
        if (snap.mouseHandler() != null) {
            acc.tandem$setMouseHandler(snap.mouseHandler());
        }
        mc.screen = snap.screen();
        if (mc.options != null) {
            mc.options.setCameraType(snap.cameraType());
            mc.options.hideGui = snap.hideGui();
            mc.options.smoothCamera = snap.smoothCamera();
        }
        if (snap.lastInputType() != null) {
            acc.tandem$setLastInputType(snap.lastInputType());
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
        if (ctx.gameRenderer() != null) {
            acc.tandem$setGameRenderer(ctx.gameRenderer());
        }
        if (ctx.levelRenderer() != null) {
            acc.tandem$setLevelRenderer(ctx.levelRenderer());
        }
        if (ctx.particleEngine() != null) {
            acc.tandem$setParticleEngine(ctx.particleEngine());
        }
        if (ctx.gui() != null) {
            acc.tandem$setGui(ctx.gui());
        }
        if (ctx.toast() != null) {
            acc.tandem$setToast(ctx.toast());
        }
        if (ctx.mouseHandler() != null) {
            acc.tandem$setMouseHandler(ctx.mouseHandler());
        }
        mc.screen = ctx.screen();
        if (mc.options != null) {
            mc.options.setCameraType(ctx.cameraType());
            mc.options.hideGui = ctx.hideGui();
            mc.options.smoothCamera = ctx.smoothCamera();
        }
        acc.tandem$setLastInputType(ctx.lastInputType());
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
        if (mc.gameRenderer != null) {
            ctx.setGameRenderer(mc.gameRenderer);
        }
        if (mc.levelRenderer != null) {
            ctx.setLevelRenderer(mc.levelRenderer);
        }
        if (mc.gui != null) {
            ctx.setGui(mc.gui);
        }
        if (mc.getToasts() != null) {
            ctx.setToast(mc.getToasts());
        }
        if (mc.mouseHandler != null) {
            ctx.setMouseHandler(mc.mouseHandler);
        }
        ctx.setScreen(mc.screen);
        if (mc.options != null) {
            ctx.setCameraType(mc.options.getCameraType());
            ctx.setHideGui(mc.options.hideGui);
            ctx.setSmoothCamera(mc.options.smoothCamera);
        }
        ctx.setLastInputType(acc.tandem$getLastInputType());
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
            @Nullable GameRenderer gameRenderer,
            @Nullable LevelRenderer levelRenderer,
            @Nullable ParticleEngine particleEngine,
            @Nullable Gui gui,
            @Nullable ToastComponent toast,
            @Nullable MouseHandler mouseHandler,
            @Nullable Screen screen,
            CameraType cameraType,
            boolean hideGui,
            boolean smoothCamera,
            @Nullable InputType lastInputType,
            @Nullable Connection pendingConnection,
            int missTime,
            int rightClickDelay
    ) {}
}

package dev.tandemcraft.session;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import dev.tandemcraft.context.PlayerKeyState;
import dev.tandemcraft.render.backend.RendererRegistry;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Isolated per-player client state swapped into {@link Minecraft} during ticks,
 * packet handling, input processing, and viewport rendering.
 */
public final class PlayerContext {
    private @Nullable LocalPlayer player;
    private @Nullable ClientLevel level;
    private @Nullable MultiPlayerGameMode gameMode;
    private @Nullable Entity cameraEntity;
    private @Nullable HitResult hitResult;
    private @Nullable Entity crosshairPickEntity;

    private @Nullable Connection pendingConnection;
    private @Nullable ClientPacketListener packetListener;

    private @Nullable LevelRenderer levelRenderer;
    private @Nullable ItemInHandRenderer itemInHandRenderer;
    private @Nullable ParticleEngine particleEngine;
    private @Nullable Gui gui;
    private @Nullable Screen screen;
    private final Camera camera = new Camera();

    private float fov = 1.0f;
    private float oldFov = 1.0f;
    private float darkenWorldAmount = 0.0f;
    private float darkenWorldAmountO = 0.0f;
    private int confusionAnimationTick = 0;
    private @Nullable ItemStack itemActivationItem = null;
    private int itemActivationTicks = 0;

    private final PlayerKeyState keyState = new PlayerKeyState();
    private @Nullable RenderTarget renderTarget;
    private @Nullable Object controlifySession;

    private int missTime;
    private int rightClickDelay;

    // Isolated per-player mouse cursor state (off-screen by default so P1's OS cursor never highlights P2's slots)
    private double mouseX = -1000.0;
    private double mouseY = -1000.0;
    private boolean mouseGrabbed = true;
    private double accumulatedDX = 0.0;
    private double accumulatedDY = 0.0;

    public void ensureRenderTarget(int width, int height) {
        int safeW = Math.max(1, width);
        int safeH = Math.max(1, height);
        if (renderTarget == null) {
            renderTarget = new TextureTarget(safeW, safeH, true, Minecraft.ON_OSX);
            renderTarget.setClearColor(0.0f, 0.0f, 0.0f, 1.0f);
        } else if (renderTarget.width != safeW || renderTarget.height != safeH) {
            renderTarget.resize(safeW, safeH, Minecraft.ON_OSX);
        }
    }

    public void ensureSecondaryRenderComponents(Minecraft minecraft, PlayerSlot slot) {
        if (this.levelRenderer == null) {
            this.levelRenderer = RendererRegistry.get().activeBackend().createLevelRenderer(minecraft, slot);
        }
        if (this.itemInHandRenderer == null) {
            this.itemInHandRenderer = new ItemInHandRenderer(
                    minecraft,
                    minecraft.getEntityRenderDispatcher(),
                    minecraft.getItemRenderer()
            );
        }
        // Share Minecraft's primary ParticleEngine so all vanilla & modded particle sprite atlases
        // loaded during resource reload remain valid without re-running resource reloads.
        this.particleEngine = null;
        if (this.gui == null) {
            this.gui = new Gui(minecraft);
        }
    }

    public void disconnectNetwork(Component reason) {
        if (packetListener != null && packetListener.getConnection().isConnected()) {
            packetListener.getConnection().disconnect(reason);
        }
        if (pendingConnection != null && pendingConnection.isConnected()) {
            pendingConnection.disconnect(reason);
        }
        packetListener = null;
        pendingConnection = null;
    }

    public void dispose(PlayerSlot slot) {
        disconnectNetwork(Component.literal("Left split-screen"));
        RendererRegistry.get().notifyPlayerDisposed(slot);

        if (levelRenderer != null) {
            try {
                levelRenderer.setLevel(null);
            } catch (Throwable ignored) {}
            levelRenderer = null;
        }
        if (renderTarget != null) {
            try {
                renderTarget.destroyBuffers();
            } catch (Throwable ignored) {}
            renderTarget = null;
        }

        player = null;
        level = null;
        gameMode = null;
        cameraEntity = null;
        hitResult = null;
        crosshairPickEntity = null;
        itemInHandRenderer = null;
        particleEngine = null;
        gui = null;
        screen = null;
        fov = 1.0f;
        oldFov = 1.0f;
        darkenWorldAmount = 0.0f;
        darkenWorldAmountO = 0.0f;
        confusionAnimationTick = 0;
        itemActivationItem = null;
        itemActivationTicks = 0;
        keyState.clearAll();
    }

    public @Nullable LocalPlayer player() { return player; }
    public void setPlayer(@Nullable LocalPlayer player) { this.player = player; }

    public @Nullable ClientLevel level() { return level; }
    public void setLevel(@Nullable ClientLevel level) { this.level = level; }

    public @Nullable MultiPlayerGameMode gameMode() { return gameMode; }
    public void setGameMode(@Nullable MultiPlayerGameMode gameMode) { this.gameMode = gameMode; }

    public @Nullable Entity cameraEntity() { return cameraEntity; }
    public void setCameraEntity(@Nullable Entity cameraEntity) { this.cameraEntity = cameraEntity; }

    public @Nullable HitResult hitResult() { return hitResult; }
    public void setHitResult(@Nullable HitResult hitResult) { this.hitResult = hitResult; }

    public @Nullable Entity crosshairPickEntity() { return crosshairPickEntity; }
    public void setCrosshairPickEntity(@Nullable Entity crosshairPickEntity) { this.crosshairPickEntity = crosshairPickEntity; }

    public @Nullable Connection pendingConnection() { return pendingConnection; }
    public void setPendingConnection(@Nullable Connection pendingConnection) { this.pendingConnection = pendingConnection; }

    public @Nullable ClientPacketListener packetListener() { return packetListener; }
    public void setPacketListener(@Nullable ClientPacketListener packetListener) { this.packetListener = packetListener; }

    public @Nullable LevelRenderer levelRenderer() { return levelRenderer; }
    public void setLevelRenderer(@Nullable LevelRenderer levelRenderer) { this.levelRenderer = levelRenderer; }

    public @Nullable ItemInHandRenderer itemInHandRenderer() { return itemInHandRenderer; }
    public void setItemInHandRenderer(@Nullable ItemInHandRenderer itemInHandRenderer) { this.itemInHandRenderer = itemInHandRenderer; }

    public float fov() { return fov; }
    public void setFov(float fov) { this.fov = fov; }

    public float oldFov() { return oldFov; }
    public void setOldFov(float oldFov) { this.oldFov = oldFov; }

    public float darkenWorldAmount() { return darkenWorldAmount; }
    public void setDarkenWorldAmount(float darkenWorldAmount) { this.darkenWorldAmount = darkenWorldAmount; }

    public float darkenWorldAmountO() { return darkenWorldAmountO; }
    public void setDarkenWorldAmountO(float darkenWorldAmountO) { this.darkenWorldAmountO = darkenWorldAmountO; }

    public int confusionAnimationTick() { return confusionAnimationTick; }
    public void setConfusionAnimationTick(int confusionAnimationTick) { this.confusionAnimationTick = confusionAnimationTick; }

    public @Nullable ItemStack itemActivationItem() { return itemActivationItem; }
    public void setItemActivationItem(@Nullable ItemStack itemActivationItem) { this.itemActivationItem = itemActivationItem; }

    public int itemActivationTicks() { return itemActivationTicks; }
    public void setItemActivationTicks(int itemActivationTicks) { this.itemActivationTicks = itemActivationTicks; }

    public @Nullable ParticleEngine particleEngine() { return particleEngine; }
    public void setParticleEngine(@Nullable ParticleEngine particleEngine) { this.particleEngine = particleEngine; }

    public @Nullable Gui gui() { return gui; }
    public void setGui(@Nullable Gui gui) { this.gui = gui; }

    public @Nullable Screen screen() { return screen; }
    public void setScreen(@Nullable Screen screen) { this.screen = screen; }

    public Camera camera() { return camera; }

    public PlayerKeyState keyState() { return keyState; }

    public @Nullable RenderTarget renderTarget() { return renderTarget; }
    public void setRenderTarget(@Nullable RenderTarget renderTarget) { this.renderTarget = renderTarget; }

    public @Nullable Object controlifySession() { return controlifySession; }
    public void setControlifySession(@Nullable Object controlifySession) { this.controlifySession = controlifySession; }

    public int missTime() { return missTime; }
    public void setMissTime(int missTime) { this.missTime = missTime; }

    public int rightClickDelay() { return rightClickDelay; }
    public void setRightClickDelay(int rightClickDelay) { this.rightClickDelay = rightClickDelay; }

    public double mouseX() { return mouseX; }
    public void setMouseX(double mouseX) { this.mouseX = mouseX; }

    public double mouseY() { return mouseY; }
    public void setMouseY(double mouseY) { this.mouseY = mouseY; }

    public boolean mouseGrabbed() { return mouseGrabbed; }
    public void setMouseGrabbed(boolean mouseGrabbed) { this.mouseGrabbed = mouseGrabbed; }

    public double accumulatedDX() { return accumulatedDX; }
    public void setAccumulatedDX(double accumulatedDX) { this.accumulatedDX = accumulatedDX; }

    public double accumulatedDY() { return accumulatedDY; }
    public void setAccumulatedDY(double accumulatedDY) { this.accumulatedDY = accumulatedDY; }
}

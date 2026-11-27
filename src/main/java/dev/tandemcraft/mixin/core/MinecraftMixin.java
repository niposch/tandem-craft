package dev.tandemcraft.mixin.core;

import dev.tandemcraft.TandemCraft;
import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.context.ViewportOverride;
import dev.tandemcraft.input.InputRouter;
import dev.tandemcraft.mixin.accessor.ServerConnectionListenerAccessor;
import dev.tandemcraft.network.SessionConnector;
import dev.tandemcraft.network.WorldConnectionTarget;
import dev.tandemcraft.render.SplitRenderOrchestrator;
import dev.tandemcraft.render.backend.RendererRegistry;
import dev.tandemcraft.session.ConnectionState;
import dev.tandemcraft.session.PlayerSlot;
import dev.tandemcraft.session.SplitSessionManager;
import dev.tandemcraft.testing.IntegrationTestMode;
import dev.tandemcraft.testing.IntegrationTestRunner;
import io.netty.channel.ChannelFuture;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.chat.ChatListener;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.client.sounds.MusicManager;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.server.network.ServerConnectionListener;
import net.neoforged.neoforge.client.ClientHooks;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.net.SocketAddress;
import java.util.List;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Shadow
    @Nullable
    public abstract IntegratedServer getSingleplayerServer();

    @Shadow
    @Nullable
    public abstract ServerData getCurrentServer();

    @Shadow
    private volatile boolean pause;

    @org.spongepowered.asm.mixin.Unique
    private final java.util.Deque<ViewportOverride.Scope> tandem$setScreenViewportStack = new java.util.ArrayDeque<>();

    /**
     * Prevents {@link Minecraft#runTick} from setting {@code this.pause = true} and freezing
     * {@code DeltaTracker} interpolation on every frame when Player 1 opens PauseScreen while
     * other split-screen players are still actively playing (eliminates Smart Pause stutter).
     */
    @Redirect(
            method = "runTick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/server/IntegratedServer;isPublished()Z"
            )
    )
    private boolean tandem$smartPausePreventsFrameFreeze(IntegratedServer server) {
        return server.isPublished() || !SplitSessionManager.get().shouldPauseIntegratedServer(true);
    }

    /**
     * Ensures Primary's screens initialize with Primary's split-screen viewport dimensions
     * immediately upon {@code setScreen} (rather than full-window width for 1 frame).
     */
    @Inject(method = "setScreen", at = @At("HEAD"))
    private void tandem$pushPrimaryViewportForSetScreen(@Nullable Screen screen, CallbackInfo ci) {
        Minecraft self = (Minecraft) (Object) this;
        boolean isFullWindowMenu = screen instanceof net.minecraft.client.gui.screens.TitleScreen
                || screen instanceof net.minecraft.client.gui.screens.GenericMessageScreen
                || screen instanceof net.minecraft.client.gui.screens.DisconnectedScreen;
        if (screen != null
                && !isFullWindowMenu
                && !ContextManager.isInSecondaryContext()
                && ViewportOverride.current() == null
                && SplitSessionManager.get().isSplitScreenActive()
                && SplitSessionManager.get().activeTarget() != null) {
            PlayerSlot primary = SplitSessionManager.get().primarySlot();
            if (primary.viewportRect() != null && self.getWindow() != null) {
                double baseScale = self.getWindow().getGuiScale();
                tandem$setScreenViewportStack.push(
                        ViewportOverride.push(new ViewportOverride(primary.viewportRect(), baseScale, primary.guiScaleOverride()))
                );
                return;
            }
        }
        tandem$setScreenViewportStack.push(() -> {});
    }

    @Inject(method = "setScreen", at = @At("RETURN"))
    private void tandem$popPrimaryViewportForSetScreen(@Nullable Screen screen, CallbackInfo ci) {
        if (!tandem$setScreenViewportStack.isEmpty()) {
            tandem$setScreenViewportStack.pop().close();
        }
    }

    /**
     * Runs vanilla's real {@link Minecraft#tick()} for Primary and then for every connected
     * in-world secondary player inside their isolated {@link ContextManager} scope.
     */
    @Redirect(
            method = "runTick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/Minecraft;tick()V"
            )
    )
    private void tandem$tickAllPlayers(Minecraft self) {
        SplitSessionManager.get().processPendingRemovals();

        // Smart pause enforcement for IntegratedServer when 2+ local players are active
        if (this.pause && !SplitSessionManager.get().shouldPauseIntegratedServer(true)) {
            this.pause = false;
        }

        // 1. Keep Controlify's managed split-screen state synchronized BEFORE Primary ticks
        //    so Controlify's client-tick-start hook never auto-switches controllers in-world.
        SplitSessionManager.get().syncControlifyMultiplayerState();

        // 2. Primary player tick (full vanilla tick + global singletons)
        self.tick();

        // 3. Tick secondary network connections & unified per-slot Controlify controller sessions
        SessionConnector.get().tickSecondaryConnections();
        InputRouter.get().tickInputs(self);

        // 4. Run vanilla Minecraft.tick() for every connected in-world secondary player
        for (PlayerSlot secondary : SplitSessionManager.get().secondarySlots()) {
            if (secondary.connectionState() != ConnectionState.CONNECTED || !secondary.isInWorld()) {
                continue;
            }
            try (ContextManager.Scope ignored = ContextManager.push(secondary, true)) {
                self.tick();
            } catch (Throwable t) {
                TandemCraft.LOGGER.error("Error ticking secondary player slot {}", secondary.playerNumber(), t);
            }
        }

        SplitSessionManager.get().processPendingRemovals();

        // 4. Advance hidden-window automated integration tests when enabled
        if (IntegrationTestMode.isEnabled()) {
            IntegrationTestRunner.get().onClientTick(self);
        }
    }

    // --- Global-only singletons skipped when Minecraft.tick() runs for secondary players ---

    @Redirect(
            method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/client/ClientHooks;fireClientTickPre()V")
    )
    private void tandem$fireClientTickPreOnce() {
        if (!ContextManager.isInSecondaryContext()) {
            ClientHooks.fireClientTickPre();
        }
    }

    @Redirect(
            method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/client/ClientHooks;fireClientTickPost()V")
    )
    private void tandem$fireClientTickPostOnce() {
        if (!ContextManager.isInSecondaryContext()) {
            ClientHooks.fireClientTickPost();
        }
    }

    @Redirect(
            method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/TextureManager;tick()V")
    )
    private void tandem$tickTexturesOnce(TextureManager textureManager) {
        if (!ContextManager.isInSecondaryContext()) {
            textureManager.tick();
        }
    }

    @Redirect(
            method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/MusicManager;tick()V")
    )
    private void tandem$tickMusicOnce(MusicManager musicManager) {
        if (!ContextManager.isInSecondaryContext()) {
            musicManager.tick();
        }
    }

    @Redirect(
            method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/SoundManager;tick(Z)V")
    )
    private void tandem$tickSoundOnce(SoundManager soundManager, boolean isGamePaused) {
        if (!ContextManager.isInSecondaryContext()) {
            soundManager.tick(isGamePaused);
        }
    }

    @Redirect(
            method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/ParticleEngine;tick()V")
    )
    private void tandem$tickParticlesOnce(ParticleEngine particleEngine) {
        if (!ContextManager.isInSecondaryContext()) {
            particleEngine.tick();
        }
    }

    @Redirect(
            method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyboardHandler;tick()V")
    )
    private void tandem$tickKeyboardOnce(KeyboardHandler keyboardHandler) {
        if (!ContextManager.isInSecondaryContext()) {
            keyboardHandler.tick();
        }
    }

    @Redirect(
            method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/chat/ChatListener;tick()V")
    )
    private void tandem$tickChatListenerOnce(ChatListener chatListener) {
        if (!ContextManager.isInSecondaryContext()) {
            chatListener.tick();
        }
    }

    /**
     * Allows controller-bound secondary players to continuously break blocks ({@code continueAttack})
     * without requiring the OS mouse cursor to be grabbed.
     */
    @Redirect(
            method = "handleKeybinds",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MouseHandler;isMouseGrabbed()Z")
    )
    private boolean tandem$allowSecondaryContinuousMining(MouseHandler mouseHandler) {
        return ContextManager.isInSecondaryContext() || mouseHandler.isMouseGrabbed();
    }

    /**
     * Prevents secondary players joining or switching worlds from silencing the host's SoundManager.
     */
    @Redirect(
            method = "updateScreenAndTick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/SoundManager;stop()V")
    )
    private void tandem$keepSoundOnSecondaryLevelChange(SoundManager soundManager) {
        if (!ContextManager.isInSecondaryContext()) {
            soundManager.stop();
        }
    }

    @Redirect(
            method = "runTick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/GameRenderer;render(Lnet/minecraft/client/DeltaTracker;Z)V"
            )
    )
    private void tandem$renderSplitScreenViewports(GameRenderer gameRenderer, DeltaTracker deltaTracker, boolean renderLevel) {
        Minecraft self = (Minecraft) (Object) this;
        InputRouter.get().processControllerLook(deltaTracker.getGameTimeDeltaTicks());
        if (!SplitRenderOrchestrator.get().renderSplitFrame(self, deltaTracker, renderLevel)) {
            gameRenderer.render(deltaTracker, renderLevel);
        }
    }

    @Inject(method = "isPaused", at = @At("RETURN"), cancellable = true)
    private void tandem$applySmartPause(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValue()) {
            cir.setReturnValue(SplitSessionManager.get().shouldPauseIntegratedServer(true));
        }
    }

    @Inject(method = "updateLevelInEngines", at = @At("TAIL"))
    private void tandem$onPrimaryLevelLoaded(@Nullable ClientLevel level, CallbackInfo ci) {
        if (ContextManager.isInSecondaryContext()) {
            PlayerSlot secondary = ContextManager.currentSlot();
            if (secondary != null) {
                RendererRegistry.get().notifyExtensionsLevelChanged(secondary, level);
            }
            return;
        }
        if (level == null) {
            return;
        }

        WorldConnectionTarget target = resolveCurrentTarget();
        if (target != null) {
            SplitSessionManager.get().onPrimaryWorldJoined(target);
        }
    }

    /**
     * If a secondary player triggers disconnect (e.g. clicks "Save and Quit" / "Disconnect" on their PauseScreen),
     * cleanly remove ONLY that secondary player instead of shutting down Player 1's world!
     */
    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;Z)V", at = @At("HEAD"), cancellable = true)
    private void tandem$onDisconnect(Screen nextScreen, boolean keepResourcePacks, CallbackInfo ci) {
        if (ContextManager.isInSecondaryContext()) {
            SplitSessionManager.get().requestRemoveSlot(ContextManager.currentSlot());
            ci.cancel();
            return;
        }
        SplitSessionManager.get().onPrimaryWorldLeft();
    }

    @Inject(method = "resizeDisplay", at = @At("TAIL"))
    private void tandem$onResizeDisplay(CallbackInfo ci) {
        SplitSessionManager.get().recomputeLayout();
    }

    @Inject(method = "stop", at = @At("HEAD"))
    private void tandem$logUnexpectedStop(CallbackInfo ci) {
        if (IntegrationTestMode.isEnabled() && !IntegrationTestRunner.get().isFinished()) {
            TandemCraft.LOGGER.warn("Minecraft.stop() invoked before integration tests finished!", new Throwable("stop() stacktrace"));
        }
    }

    @Inject(
            method = "destroy",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/lang/System;exit(I)V"
            )
    )
    private void tandem$onDestroyExitIntegrationTest(CallbackInfo ci) {
        if (IntegrationTestMode.isEnabled() && IntegrationTestRunner.get().shouldExitWithFailure()) {
            System.exit(1);
        }
    }

    private @Nullable WorldConnectionTarget resolveCurrentTarget() {
        IntegratedServer integratedServer = this.getSingleplayerServer();
        if (integratedServer != null) {
            ServerConnectionListener listener = integratedServer.getConnection();
            if (listener != null) {
                List<ChannelFuture> channels = ((ServerConnectionListenerAccessor) listener).tandem$getChannels();
                for (ChannelFuture future : channels) {
                    SocketAddress addr = future.channel().localAddress();
                    if (addr != null) {
                        SessionConnector.get().setIntegratedServerLocalAddress(addr);
                        return new WorldConnectionTarget.LocalIntegratedServer(addr);
                    }
                }
            }
        }

        ServerData serverData = this.getCurrentServer();
        if (serverData != null && serverData.ip != null && !serverData.ip.isBlank()) {
            ServerAddress parsed = ServerAddress.parseString(serverData.ip);
            return new WorldConnectionTarget.RemoteServer(parsed, serverData);
        }
        return null;
    }
}

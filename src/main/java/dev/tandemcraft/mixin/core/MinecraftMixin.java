package dev.tandemcraft.mixin.core;

import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.input.InputRouter;
import dev.tandemcraft.mixin.accessor.GameRendererAccessor;
import dev.tandemcraft.mixin.accessor.ServerConnectionListenerAccessor;
import dev.tandemcraft.network.SessionConnector;
import dev.tandemcraft.network.WorldConnectionTarget;
import dev.tandemcraft.render.SplitRenderOrchestrator;
import dev.tandemcraft.session.ConnectionState;
import dev.tandemcraft.session.PlayerSlot;
import dev.tandemcraft.session.SplitSessionManager;
import dev.tandemcraft.testing.IntegrationTestMode;
import dev.tandemcraft.testing.IntegrationTestRunner;
import io.netty.channel.ChannelFuture;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.network.ServerConnectionListener;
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

    @Redirect(
            method = "runTick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/GameRenderer;render(Lnet/minecraft/client/DeltaTracker;Z)V"
            )
    )
    private void tandem$renderSplitScreenViewports(GameRenderer gameRenderer, DeltaTracker deltaTracker, boolean renderLevel) {
        Minecraft self = (Minecraft) (Object) this;
        InputRouter.get().processSecondaryLook(deltaTracker.getGameTimeDeltaTicks());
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

    @Inject(method = "tick", at = @At("TAIL"))
    private void tandem$tickSecondaryPlayers(CallbackInfo ci) {
        Minecraft self = (Minecraft) (Object) this;
        if (ContextManager.isInSecondaryContext()) {
            return;
        }

        // Smart pause enforcement for IntegratedServer when 2+ local players are active
        if (this.pause && !SplitSessionManager.get().shouldPauseIntegratedServer(true)) {
            this.pause = false;
        }

        SessionConnector.get().tickSecondaryConnections();
        InputRouter.get().tickInputs(self);

        for (PlayerSlot secondary : SplitSessionManager.get().secondarySlots()) {
            if (secondary.connectionState() != ConnectionState.CONNECTED || !secondary.isInWorld()) {
                continue;
            }
            try (ContextManager.Scope ignored = ContextManager.push(secondary, true)) {
                if (self.screen != null) {
                    self.screen.tick();
                } else {
                    if (self.gameRenderer != null) {
                        self.gameRenderer.pick(1.0F);
                    }
                    ((dev.tandemcraft.mixin.accessor.MinecraftAccessor) self).tandem$handleKeybinds();
                }
                if (self.gameMode != null) {
                    self.gameMode.tick();
                }
                if (self.level != null) {
                    self.level.tickEntities();
                    self.level.tick(() -> true);
                }
                if (self.levelRenderer != null) {
                    self.levelRenderer.tick();
                }
                if (self.gameRenderer != null) {
                    GameRendererAccessor gr = (GameRendererAccessor) self.gameRenderer;
                    gr.tandem$tickFov();
                    gr.tandem$getMainCamera().tick();
                    gr.tandem$getItemInHandRenderer().tick();
                }
                if (self.gui != null) {
                    self.gui.tick(false);
                }
            }
        }

        if (IntegrationTestMode.isEnabled()) {
            IntegrationTestRunner.get().onClientTick(self);
        }
    }

    @Inject(method = "updateLevelInEngines", at = @At("TAIL"))
    private void tandem$onPrimaryLevelLoaded(@Nullable ClientLevel level, CallbackInfo ci) {
        if (ContextManager.isInSecondaryContext() || level == null) {
            return;
        }

        WorldConnectionTarget target = resolveCurrentTarget();
        if (target != null) {
            SplitSessionManager.get().onPrimaryWorldJoined(target);
        }
    }

    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;Z)V", at = @At("HEAD"))
    private void tandem$onPrimaryDisconnect(Screen nextScreen, boolean keepResourcePacks, CallbackInfo ci) {
        if (!ContextManager.isInSecondaryContext()) {
            SplitSessionManager.get().onPrimaryWorldLeft();
        }
    }

    @Inject(method = "resizeDisplay", at = @At("TAIL"))
    private void tandem$onResizeDisplay(CallbackInfo ci) {
        SplitSessionManager.get().recomputeLayout();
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

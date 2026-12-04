package dev.tandemcraft.mixin.core;

import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.context.ViewportOverride;
import dev.tandemcraft.input.InputRouter;
import dev.tandemcraft.session.PlayerSlot;
import dev.tandemcraft.session.SplitSessionManager;
import dev.tandemcraft.testing.IntegrationTestMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayDeque;
import java.util.Deque;

@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    private boolean mouseGrabbed;

    @Unique
    private final Deque<ViewportOverride.Scope> tandem$viewportScopes = new ArrayDeque<>();

    @Unique
    private void tandem$pushPrimaryGuiViewportIfNeeded() {
        if (!ContextManager.isInSecondaryContext()
                && !this.mouseGrabbed
                && this.minecraft.screen != null
                && ViewportOverride.current() == null
                && SplitSessionManager.get().isSplitScreenActive()) {
            PlayerSlot primary = SplitSessionManager.get().primarySlot();
            if (primary.viewportRect() != null && this.minecraft.getWindow() != null) {
                double baseScale = this.minecraft.getWindow().getGuiScale();
                tandem$viewportScopes.push(
                        ViewportOverride.push(new ViewportOverride(primary.viewportRect(), baseScale, primary.guiScaleOverride()))
                );
                return;
            }
        }
        tandem$viewportScopes.push(() -> {});
    }

    @Unique
    private void tandem$popPrimaryGuiViewport() {
        if (!tandem$viewportScopes.isEmpty()) {
            tandem$viewportScopes.pop().close();
        }
    }

    @Inject(method = "onPress", at = @At("HEAD"), cancellable = true)
    private void tandem$routeMousePress(long windowPointer, int button, int action, int modifiers, CallbackInfo ci) {
        if (!ContextManager.isInSecondaryContext() && !InputRouter.get().shouldAcceptPrimaryGlfwInput()) {
            ci.cancel();
            return;
        }
        tandem$pushPrimaryGuiViewportIfNeeded();
    }

    @Inject(method = "onPress", at = @At("RETURN"))
    private void tandem$afterMousePress(long windowPointer, int button, int action, int modifiers, CallbackInfo ci) {
        tandem$popPrimaryGuiViewport();
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void tandem$beforeMouseScroll(long windowPointer, double xOffset, double yOffset, CallbackInfo ci) {
        if (!ContextManager.isInSecondaryContext() && !InputRouter.get().shouldAcceptPrimaryGlfwInput()) {
            ci.cancel();
            return;
        }
        tandem$pushPrimaryGuiViewportIfNeeded();
    }

    @Inject(method = "onScroll", at = @At("RETURN"))
    private void tandem$afterMouseScroll(long windowPointer, double xOffset, double yOffset, CallbackInfo ci) {
        tandem$popPrimaryGuiViewport();
    }

    @Inject(method = "onMove", at = @At("HEAD"), cancellable = true)
    private void tandem$routeMouseMove(long windowPointer, double xpos, double ypos, CallbackInfo ci) {
        if (!ContextManager.isInSecondaryContext() && !InputRouter.get().shouldAcceptPrimaryGlfwInput()) {
            ci.cancel();
            return;
        }
        tandem$pushPrimaryGuiViewportIfNeeded();
    }

    @Inject(method = "onMove", at = @At("RETURN"))
    private void tandem$afterMouseMove(long windowPointer, double xpos, double ypos, CallbackInfo ci) {
        tandem$popPrimaryGuiViewport();
    }

    @Inject(method = "handleAccumulatedMovement", at = @At("HEAD"))
    private void tandem$beforeAccumulatedMovement(CallbackInfo ci) {
        tandem$pushPrimaryGuiViewportIfNeeded();
    }

    @Inject(method = "handleAccumulatedMovement", at = @At("RETURN"))
    private void tandem$afterAccumulatedMovement(CallbackInfo ci) {
        tandem$popPrimaryGuiViewport();
    }

    /**
     * Secondary players' private MouseHandlers are driven by Controlify's VirtualMouseHandler,
     * so they should process simulated moves even when the OS window is unfocused.
     */
    @Redirect(
            method = {"onMove", "handleAccumulatedMovement"},
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/Minecraft;isWindowActive()Z"
            )
    )
    private boolean tandem$secondaryVirtualMouseIgnoresFocus(Minecraft minecraft) {
        return ContextManager.isInSecondaryContext() || IntegrationTestMode.isEnabled() || minecraft.isWindowActive();
    }

    /**
     * Prevents secondary split-screen slots (and hidden integration tests) from calling GLFW cursor grab/lock
     * on the OS mouse owned by Player 1.
     */
    @Inject(method = "grabMouse", at = @At("HEAD"), cancellable = true)
    private void tandem$guardGrabMouse(CallbackInfo ci) {
        if (ContextManager.isInSecondaryContext() || IntegrationTestMode.isEnabled()) {
            this.mouseGrabbed = true;
            ci.cancel();
        }
    }

    /**
     * Prevents secondary split-screen slots opening inventories/pause menus from ungrabbing Player 1's OS mouse.
     */
    @Inject(method = "releaseMouse", at = @At("HEAD"), cancellable = true)
    private void tandem$guardReleaseMouse(CallbackInfo ci) {
        if (ContextManager.isInSecondaryContext() || IntegrationTestMode.isEnabled()) {
            this.mouseGrabbed = false;
            ci.cancel();
        }
    }
}

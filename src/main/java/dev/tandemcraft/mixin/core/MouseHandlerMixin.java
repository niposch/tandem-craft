package dev.tandemcraft.mixin.core;

import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.input.InputRouter;
import dev.tandemcraft.testing.IntegrationTestMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Shadow
    private boolean mouseGrabbed;

    @Inject(method = "onPress", at = @At("HEAD"), cancellable = true)
    private void tandem$routeMousePress(long windowPointer, int button, int action, int modifiers, CallbackInfo ci) {
        if (!ContextManager.isInSecondaryContext() && !InputRouter.get().shouldAcceptPrimaryGlfwInput()) {
            ci.cancel();
        }
    }

    @Inject(method = "onMove", at = @At("HEAD"), cancellable = true)
    private void tandem$routeMouseMove(long windowPointer, double xpos, double ypos, CallbackInfo ci) {
        if (!ContextManager.isInSecondaryContext() && !InputRouter.get().shouldAcceptPrimaryGlfwInput()) {
            ci.cancel();
        }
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

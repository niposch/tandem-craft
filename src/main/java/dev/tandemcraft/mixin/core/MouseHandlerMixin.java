package dev.tandemcraft.mixin.core;

import dev.tandemcraft.input.InputRouter;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Inject(method = "onPress", at = @At("HEAD"), cancellable = true)
    private void tandem$routeMousePress(long windowPointer, int button, int action, int modifiers, CallbackInfo ci) {
        if (!InputRouter.get().shouldAcceptPrimaryGlfwInput()) {
            ci.cancel();
        }
    }

    @Inject(method = "onMove", at = @At("HEAD"), cancellable = true)
    private void tandem$routeMouseMove(long windowPointer, double xpos, double ypos, CallbackInfo ci) {
        if (!InputRouter.get().shouldAcceptPrimaryGlfwInput()) {
            ci.cancel();
        }
    }
}

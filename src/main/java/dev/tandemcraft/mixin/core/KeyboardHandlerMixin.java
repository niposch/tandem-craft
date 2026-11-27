package dev.tandemcraft.mixin.core;

import dev.tandemcraft.input.InputRouter;
import net.minecraft.client.KeyboardHandler;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void tandem$routeKeyboardInput(long windowPointer, int key, int scanCode, int action, int modifiers, CallbackInfo ci) {
        if (key == GLFW.GLFW_KEY_F8 || key == GLFW.GLFW_KEY_F9) {
            return;
        }
        if (!InputRouter.get().shouldAcceptPrimaryGlfwInput()) {
            ci.cancel();
        }
    }
}

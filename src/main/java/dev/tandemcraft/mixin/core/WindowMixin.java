package dev.tandemcraft.mixin.core;

import com.mojang.blaze3d.platform.Window;
import dev.tandemcraft.context.ViewportOverride;
import dev.tandemcraft.testing.IntegrationTestMode;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Window.class)
public abstract class WindowMixin {
    @Shadow private int width;
    @Shadow private int height;
    @Shadow private int framebufferWidth;
    @Shadow private int framebufferHeight;

    /**
     * When running automated integration tests, keep the GLFW window hidden and unfocused
     * so tests run a full OpenGL 4.6 / Sodium 0.8 pipeline without disrupting the user's desktop.
     */
    @Inject(
            method = "<init>",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/glfw/GLFW;glfwDefaultWindowHints()V",
                    shift = At.Shift.AFTER
            )
    )
    private void tandem$hideWindowForIntegrationTests(CallbackInfo ci) {
        if (IntegrationTestMode.isEnabled()) {
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_FOCUSED, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_FOCUS_ON_SHOW, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_AUTO_ICONIFY, GLFW.GLFW_FALSE);
        }
    }

    @Inject(method = "getWidth", at = @At("HEAD"), cancellable = true)
    private void tandem$overrideWidth(CallbackInfoReturnable<Integer> cir) {
        ViewportOverride override = ViewportOverride.current();
        if (override != null) {
            cir.setReturnValue(override.physicalWidth());
        }
    }

    @Inject(method = "getHeight", at = @At("HEAD"), cancellable = true)
    private void tandem$overrideHeight(CallbackInfoReturnable<Integer> cir) {
        ViewportOverride override = ViewportOverride.current();
        if (override != null) {
            cir.setReturnValue(override.physicalHeight());
        }
    }

    @Inject(method = "getScreenWidth", at = @At("HEAD"), cancellable = true)
    private void tandem$overrideScreenWidth(CallbackInfoReturnable<Integer> cir) {
        ViewportOverride override = ViewportOverride.current();
        if (override != null) {
            int fbW = Math.max(1, this.framebufferWidth);
            int scaled = Math.max(1, (int) Math.round(override.physicalWidth() * (double) this.width / fbW));
            cir.setReturnValue(scaled);
        }
    }

    @Inject(method = "getScreenHeight", at = @At("HEAD"), cancellable = true)
    private void tandem$overrideScreenHeight(CallbackInfoReturnable<Integer> cir) {
        ViewportOverride override = ViewportOverride.current();
        if (override != null) {
            int fbH = Math.max(1, this.framebufferHeight);
            int scaled = Math.max(1, (int) Math.round(override.physicalHeight() * (double) this.height / fbH));
            cir.setReturnValue(scaled);
        }
    }

    @Inject(method = "getGuiScaledWidth", at = @At("HEAD"), cancellable = true)
    private void tandem$overrideGuiScaledWidth(CallbackInfoReturnable<Integer> cir) {
        ViewportOverride override = ViewportOverride.current();
        if (override != null) {
            cir.setReturnValue(override.guiScaledWidth());
        }
    }

    @Inject(method = "getGuiScaledHeight", at = @At("HEAD"), cancellable = true)
    private void tandem$overrideGuiScaledHeight(CallbackInfoReturnable<Integer> cir) {
        ViewportOverride override = ViewportOverride.current();
        if (override != null) {
            cir.setReturnValue(override.guiScaledHeight());
        }
    }

    @Inject(method = "getGuiScale", at = @At("HEAD"), cancellable = true)
    private void tandem$overrideGuiScale(CallbackInfoReturnable<Double> cir) {
        ViewportOverride override = ViewportOverride.current();
        if (override != null) {
            cir.setReturnValue(override.guiScale());
        }
    }
}

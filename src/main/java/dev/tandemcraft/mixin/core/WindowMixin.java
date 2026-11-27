package dev.tandemcraft.mixin.core;

import com.mojang.blaze3d.platform.Window;
import dev.tandemcraft.context.ViewportOverride;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Window.class)
public abstract class WindowMixin {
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

package dev.tandemcraft.mixin.core;

import dev.tandemcraft.context.ContextManager;
import net.minecraft.client.tutorial.Tutorial;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tutorial progression belongs to the primary player; secondary split-screen players
 * must not advance, trigger toasts on, or mutate the primary player's tutorial state.
 */
@Mixin(Tutorial.class)
public abstract class TutorialMixin {
    @Inject(
            method = {"onInput", "onMouse", "onLookAt", "onDestroyBlock", "onOpenInventory", "onGetItem", "tick", "onInventoryAction"},
            at = @At("HEAD"),
            cancellable = true
    )
    private void tandem$ignoreTutorialForSecondaryPlayers(CallbackInfo ci) {
        if (ContextManager.isInSecondaryContext()) {
            ci.cancel();
        }
    }
}

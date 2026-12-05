package dev.tandemcraft.mixin.core;

import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.session.SplitSessionManager;
import net.minecraft.client.gui.screens.DeathScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prevents a dead secondary split-screen player clicking "Title Screen" from disconnecting
 * Player 1's world or instantiating a TitleScreen; cleanly drops out only that secondary slot.
 */
@Mixin(DeathScreen.class)
public abstract class DeathScreenMixin {
    @Inject(method = "exitToTitleScreen", at = @At("HEAD"), cancellable = true)
    private void tandem$secondaryLeaveOnDeathExit(CallbackInfo ci) {
        if (ContextManager.isInSecondaryContext()) {
            SplitSessionManager.get().requestRemoveSlot(ContextManager.currentSlot());
            ci.cancel();
        }
    }
}

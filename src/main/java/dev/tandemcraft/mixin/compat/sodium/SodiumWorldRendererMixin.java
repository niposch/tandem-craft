package dev.tandemcraft.mixin.compat.sodium;

import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.render.backend.RendererRegistry;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Propagates primary Sodium renderer reloads (e.g. render distance or quality changes)
 * to all secondary split-screen players' isolated {@link SodiumWorldRenderer} instances.
 */
@Mixin(value = SodiumWorldRenderer.class, remap = false)
public abstract class SodiumWorldRendererMixin {
    private static boolean tandem$reloadingSecondary = false;

    @Inject(method = "reload", at = @At("TAIL"))
    private void tandem$propagateReloadToSecondaryPlayers(CallbackInfo ci) {
        if (ContextManager.isInSecondaryContext() || tandem$reloadingSecondary) {
            return;
        }
        tandem$reloadingSecondary = true;
        try {
            RendererRegistry.get().activeBackend().onReloadAll();
        } finally {
            tandem$reloadingSecondary = false;
        }
    }
}

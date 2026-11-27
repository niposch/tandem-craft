package dev.tandemcraft.mixin.compat.distanthorizons;

import com.seibel.distanthorizons.core.api.internal.ClientApi;
import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.render.extension.distanthorizons.DistantHorizonsExtension;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Guards Distant Horizons' client connection lifecycle so secondary split-screen players
 * joining or disconnecting never recreate or tear down Player 1's active DH world.
 */
@Mixin(value = ClientApi.class, remap = false)
public abstract class DistantHorizonsClientApiMixin {

    @Inject(method = "onClientOnlyConnected", at = @At("HEAD"), cancellable = true)
    private void tandem$guardSecondaryConnect(CallbackInfo ci) {
        if (ContextManager.isInSecondaryContext()) {
            ci.cancel();
        }
    }

    @Inject(method = "onClientOnlyDisconnected", at = @At("HEAD"), cancellable = true)
    private void tandem$guardSecondaryDisconnect(CallbackInfo ci) {
        if (ContextManager.isInSecondaryContext()) {
            DistantHorizonsExtension.recordGuardedSecondaryDisconnect();
            ci.cancel();
        }
    }
}

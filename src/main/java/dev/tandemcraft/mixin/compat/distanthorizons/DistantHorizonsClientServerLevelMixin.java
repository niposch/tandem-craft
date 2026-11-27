package dev.tandemcraft.mixin.compat.distanthorizons;

import com.seibel.distanthorizons.core.level.DhClientServerLevel;
import com.seibel.distanthorizons.core.level.IDhClientLevel;
import com.seibel.distanthorizons.core.render.RenderBufferHandler;
import dev.tandemcraft.render.extension.distanthorizons.DistantHorizonsBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Allows far-apart secondary players in the same dimension (integrated server / singleplayer)
 * to render using their dedicated per-slot {@link RenderBufferHandler}.
 */
@Mixin(value = DhClientServerLevel.class, remap = false)
public abstract class DistantHorizonsClientServerLevelMixin {

    @Inject(method = "getRenderBufferHandler", at = @At("HEAD"), cancellable = true)
    private void tandem$overrideFarSlotBufferHandler(CallbackInfoReturnable<RenderBufferHandler> cir) {
        RenderBufferHandler override = DistantHorizonsBridge.getActiveSlotOverrideBufferHandler((IDhClientLevel) (Object) this);
        if (override != null) {
            cir.setReturnValue(override);
        }
    }
}

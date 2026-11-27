package dev.tandemcraft.mixin.compat.distanthorizons;

import com.seibel.distanthorizons.core.level.ClientLevelModule;
import com.seibel.distanthorizons.core.level.IDhClientLevel;
import dev.tandemcraft.render.extension.distanthorizons.DistantHorizonsBridge;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Routes Distant Horizons' background {@code ClientLevelModule.clientTick()} through
 * {@link DistantHorizonsBridge} while split-screen is active so LOD quadtree centering is
 * dimension-aware and race-free against render-thread context swaps.
 */
@Mixin(value = ClientLevelModule.class, remap = false)
public abstract class DistantHorizonsClientLevelModuleMixin {

    @Shadow
    @Final
    private IDhClientLevel clientLevel;

    @Shadow
    @Final
    public AtomicReference<ClientLevelModule.ClientRenderState> ClientRenderStateRef;

    @Inject(method = "clientTick", at = @At("HEAD"), cancellable = true)
    private void tandem$onClientTick(CallbackInfo ci) {
        if (DistantHorizonsBridge.handleClientLevelTick(this.clientLevel, this.ClientRenderStateRef)) {
            ci.cancel();
        }
    }
}

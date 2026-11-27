package dev.tandemcraft.mixin.compat.distanthorizons;

import com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2;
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
 * Routes Distant Horizons' background {@code ClientLevelModule.clientTick()} and forwards
 * data/cache invalidation and teardown callbacks to per-slot secondary {@code ClientRenderState}s
 * owned by {@link DistantHorizonsBridge}.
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

    @Inject(method = "OnDataSourceUpdated(Lcom/seibel/distanthorizons/core/dataObjects/fullData/sources/FullDataSourceV2;)V", at = @At("TAIL"))
    private void tandem$onDataSourceUpdated(FullDataSourceV2 fullDataSource, CallbackInfo ci) {
        if (fullDataSource != null) {
            DistantHorizonsBridge.onDataSourceUpdated(this.clientLevel, fullDataSource.getPos());
        }
    }

    @Inject(method = "reloadPos", at = @At("TAIL"))
    private void tandem$onReloadPos(long pos, CallbackInfo ci) {
        DistantHorizonsBridge.onDataSourceUpdated(this.clientLevel, pos);
    }

    @Inject(method = "clearRenderCache", at = @At("TAIL"))
    private void tandem$onClearRenderCache(CallbackInfo ci) {
        DistantHorizonsBridge.onClearRenderCache(this.clientLevel);
    }

    @Inject(method = "onGeneratorPlanChanged", at = @At("TAIL"))
    private void tandem$onGeneratorPlanChanged(CallbackInfo ci) {
        DistantHorizonsBridge.onGeneratorPlanChanged(this.clientLevel);
    }

    @Inject(method = "stopRenderer", at = @At("TAIL"))
    private void tandem$onStopRenderer(CallbackInfo ci) {
        DistantHorizonsBridge.onLevelRendererStopped(this.clientLevel);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void tandem$onClose(CallbackInfo ci) {
        DistantHorizonsBridge.onLevelRendererStopped(this.clientLevel);
    }
}

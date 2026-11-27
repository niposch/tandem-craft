package dev.tandemcraft.mixin.compat.distanthorizons;

import com.seibel.distanthorizons.core.level.ClientLevelModule;
import com.seibel.distanthorizons.core.level.DhClientLevel;
import com.seibel.distanthorizons.core.level.IDhClientLevel;
import com.seibel.distanthorizons.core.multiplayer.client.SyncOnLoadRequestQueue;
import com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos2D;
import com.seibel.distanthorizons.core.render.RenderBufferHandler;
import dev.tandemcraft.render.extension.distanthorizons.DistantHorizonsBridge;
import dev.tandemcraft.session.SplitSessionManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Integrates {@link DhClientLevel} (dedicated multiplayer server) with split-screen:
 * routes {@code clientTick()} race-free per dimension and overrides {@code getRenderBufferHandler()}
 * to return each secondary slot's dedicated per-slot {@link RenderBufferHandler}.
 */
@Mixin(value = DhClientLevel.class, remap = false)
public abstract class DistantHorizonsClientLevelMixin {

    @Shadow
    @Final
    public ClientLevelModule clientside;

    @Shadow
    public SyncOnLoadRequestQueue syncOnLoadRequestQueue;

    @Inject(method = "clientTick", at = @At("HEAD"), cancellable = true)
    private void tandem$routeClientTick(CallbackInfo ci) {
        if (!SplitSessionManager.get().isSplitScreenActive()) {
            return;
        }
        IDhClientLevel self = (IDhClientLevel) (Object) this;
        if (DistantHorizonsBridge.hasAnySlotInDhLevel(self)) {
            this.clientside.clientTick();
            if (this.syncOnLoadRequestQueue != null) {
                DhBlockPos2D anchorPos = DistantHorizonsBridge.getPrimaryOrFirstSlotPosInDhLevel(self);
                if (anchorPos != null) {
                    this.syncOnLoadRequestQueue.tick(anchorPos);
                }
            }
        }
        ci.cancel();
    }

    @Inject(method = "getRenderBufferHandler", at = @At("HEAD"), cancellable = true)
    private void tandem$overrideSlotBufferHandler(CallbackInfoReturnable<RenderBufferHandler> cir) {
        RenderBufferHandler override = DistantHorizonsBridge.getActiveSlotOverrideBufferHandler((IDhClientLevel) (Object) this);
        if (override != null) {
            cir.setReturnValue(override);
        }
    }
}

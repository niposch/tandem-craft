package dev.tandemcraft.mixin.compat.distanthorizons;

import com.seibel.distanthorizons.core.level.ClientLevelModule;
import com.seibel.distanthorizons.core.level.DhClientServerLevel;
import com.seibel.distanthorizons.core.level.IDhClientLevel;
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
 * Integrates {@link DhClientServerLevel} (singleplayer / integrated server) with split-screen:
 * <ol>
 *     <li>Routes {@code clientTick()} using thread-safe per-slot dimension snapshots instead of
 *         {@code MC_CLIENT.getWrappedClientLevel()}, so background ticks never race render-thread
 *         context swaps and cross-dimension secondary players still tick their DH level.</li>
 *     <li>Overrides {@code getRenderBufferHandler()} to return each secondary slot's dedicated
 *         per-slot {@link RenderBufferHandler}.</li>
 * </ol>
 */
@Mixin(value = DhClientServerLevel.class, remap = false)
public abstract class DistantHorizonsClientServerLevelMixin {

    @Shadow
    @Final
    public ClientLevelModule clientside;

    @Inject(method = "clientTick", at = @At("HEAD"), cancellable = true)
    private void tandem$routeClientTick(CallbackInfo ci) {
        if (!SplitSessionManager.get().isSplitScreenActive()) {
            return;
        }
        if (DistantHorizonsBridge.hasAnySlotInDhLevel((IDhClientLevel) (Object) this)) {
            this.clientside.clientTick();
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

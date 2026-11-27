package dev.tandemcraft.mixin.compat.distanthorizons;

import com.seibel.distanthorizons.core.enums.EDhDirection;
import com.seibel.distanthorizons.core.pos.DhSectionPos;
import com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos2D;
import com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree;
import com.seibel.distanthorizons.core.render.QuadTree.LodRenderSection;
import dev.tandemcraft.session.SplitSessionManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Replaces {@code IMinecraftClientWrapper.getPlayerBlockPos()} inside
 * {@link LodRenderSection#isAdjacentPosSameDetailLevel(EDhDirection)} with
 * {@code this.quadTree.getCenterBlockPos()} while split-screen is active.
 * <p>
 * {@code LodRenderSection} builds meshes on DH's background worker threads; reading
 * {@code Minecraft.getInstance().player} from a worker thread races with the render thread's
 * per-viewport context swaps and computes seam detail levels against the wrong player's position
 * when secondary players have their own {@link LodQuadTree}.
 */
@Mixin(value = LodRenderSection.class, remap = false)
public abstract class DistantHorizonsLodRenderSectionMixin {

    @Shadow
    @Final
    public long pos;

    @Shadow
    @Final
    private LodQuadTree quadTree;

    @Inject(method = "isAdjacentPosSameDetailLevel", at = @At("HEAD"), cancellable = true)
    private void tandem$useQuadTreeCenterForDetailCheck(EDhDirection direction, CallbackInfoReturnable<Boolean> cir) {
        if (!SplitSessionManager.get().isSplitScreenActive()) {
            return;
        }
        DhBlockPos2D center = this.quadTree.getCenterBlockPos();
        if (center == null) {
            return;
        }
        long adjPos = DhSectionPos.getAdjacentPos(this.pos, direction);
        byte expectedDetailLevel = (byte) (this.quadTree.calcExpectedDetailLevel(center, adjPos)
                + DhSectionPos.SECTION_MINIMUM_DETAIL_LEVEL);
        cir.setReturnValue(expectedDetailLevel == DhSectionPos.getDetailLevel(this.pos));
    }
}

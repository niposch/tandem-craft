package dev.tandemcraft.mixin.compat.distanthorizons;

import com.seibel.distanthorizons.core.util.RenderUtil;
import com.seibel.distanthorizons.core.wrapperInterfaces.minecraft.IMinecraftRenderWrapper;
import dev.tandemcraft.render.SplitRenderOrchestrator;
import dev.tandemcraft.session.SplitSessionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Prevents split-screen pane aspect ratios (such as narrow 8:9 vertical split or wide 32:9
 * horizontal split) from distorting Distant Horizons' near-clip and vanilla-to-DH fade distances.
 * <p>
 * {@code RenderUtil.getNearClipPlaneDistanceInBlocks(float)} divides the overdraw distance by
 * {@code sqrt(1 + tan^2(fov/2) * (aspect^2 + 1))}, and {@code GlDhVanillaFadeShader} computes
 * {@code uStartFadeBlockDistance = (nearClip + 16) * 1.5} and
 * {@code uEndFadeBlockDistance = (nearClip + 16) * 1.9} tuned for a normal ~16:9 viewport.
 * In 2P vertical split (aspect ~0.89), halving the aspect ratio inflates {@code nearClip} by ~27%,
 * pushing {@code uStartFadeBlockDistance} past Minecraft's vanilla render distance (e.g. 213 blocks
 * > 192 blocks at RD 12) so {@code vanilla_fade.frag}'s {@code smoothstep} stays at 0.0 and chunks
 * hard-pop into LODs instead of smoothly fading. Using the unsplit window dimensions preserves
 * identical smooth fade behavior across 1P and all split-screen layouts.
 */
@Mixin(value = RenderUtil.class, remap = false)
public abstract class DistantHorizonsRenderUtilMixin {

    @Redirect(
            method = "getNearClipPlaneDistanceInBlocks",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/seibel/distanthorizons/core/wrapperInterfaces/minecraft/IMinecraftRenderWrapper;getTargetFramebufferViewportWidth()I"
            )
    )
    private static int tandem$useUnsplitWidthForNearClip(IMinecraftRenderWrapper instance) {
        if (SplitSessionManager.get().isSplitScreenActive()) {
            int fullW = SplitRenderOrchestrator.get().fullWindowWidth();
            if (fullW > 0) {
                return fullW;
            }
        }
        return instance.getTargetFramebufferViewportWidth();
    }

    @Redirect(
            method = "getNearClipPlaneDistanceInBlocks",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/seibel/distanthorizons/core/wrapperInterfaces/minecraft/IMinecraftRenderWrapper;getTargetFramebufferViewportHeight()I"
            )
    )
    private static int tandem$useUnsplitHeightForNearClip(IMinecraftRenderWrapper instance) {
        if (SplitSessionManager.get().isSplitScreenActive()) {
            int fullH = SplitRenderOrchestrator.get().fullWindowHeight();
            if (fullH > 0) {
                return fullH;
            }
        }
        return instance.getTargetFramebufferViewportHeight();
    }
}

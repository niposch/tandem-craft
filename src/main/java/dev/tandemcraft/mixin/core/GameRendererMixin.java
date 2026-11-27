package dev.tandemcraft.mixin.core;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.tandemcraft.mixin.accessor.PostChainAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceProvider;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Ensures {@link GameRenderer#processBlurEffect(float)} always runs against the currently bound
 * viewport {@link RenderTarget} (slot FBO in split-screen, main window FBO in single-screen)
 * so PauseScreen/menu blur passes never rebind the full-window FBO or stretch buttons 2x horizontally.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    @Final
    private ResourceManager resourceManager;

    @Shadow
    @Nullable
    private PostChain blurEffect;

    @Shadow
    protected abstract void loadBlurEffect(ResourceProvider resourceProvider);

    @Inject(method = "processBlurEffect", at = @At("HEAD"))
    private void tandem$ensureBlurTargetMatchesActiveViewport(float partialTick, CallbackInfo ci) {
        RenderTarget activeTarget = this.minecraft.getMainRenderTarget();
        if (activeTarget == null) {
            return;
        }
        if (this.blurEffect == null) {
            this.loadBlurEffect(this.resourceManager);
        } else {
            PostChainAccessor accessor = (PostChainAccessor) this.blurEffect;
            if (accessor.tandem$getScreenTarget() != activeTarget) {
                this.loadBlurEffect(this.resourceManager);
            } else if (accessor.tandem$getScreenWidth() != activeTarget.width
                    || accessor.tandem$getScreenHeight() != activeTarget.height) {
                this.blurEffect.resize(activeTarget.width, activeTarget.height);
            }
        }
    }

    @Inject(method = "processBlurEffect", at = @At("RETURN"))
    private void tandem$restoreViewportAfterBlur(float partialTick, CallbackInfo ci) {
        RenderTarget activeTarget = this.minecraft.getMainRenderTarget();
        if (activeTarget != null) {
            activeTarget.bindWrite(true);
        }
    }
}

package dev.tandemcraft.mixin.compat.distanthorizons;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.seibel.distanthorizons.core.api.internal.ClientApi;
import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.render.extension.distanthorizons.DistantHorizonsExtension;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Guards Distant Horizons' client connection lifecycle and restores OpenGL depth/VAO state
 * after DH's reverse-Z render passes.
 * <p>
 * Distant Horizons renders its LODs using reverse-Z ({@code glClearDepth(0.0)} and
 * {@code glDepthFunc(GL_GREATER)}) and its {@code GLState} wrapper neither saves/restores
 * {@code GL_DEPTH_CLEAR_VALUE} nor resets Minecraft's {@link BufferUploader} VAO cache.
 * In split-screen multi-viewport rendering, leaving {@code glClearDepth(0.0)} active causes
 * subsequent {@code RenderSystem.clear(GL_DEPTH_BUFFER_BIT)} calls (between viewports and before
 * secondary hand/HUD passes) to clear depth to {@code 0.0}, discarding all forward-Z Sodium
 * chunks and HUD geometry.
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

    @Inject(method = "renderLods", at = @At("RETURN"))
    private void tandem$restoreGlAfterRenderLods(CallbackInfo ci) {
        tandem$restoreForwardZAndVao();
    }

    @Inject(method = "renderDeferredLodsForShaders", at = @At("RETURN"))
    private void tandem$restoreGlAfterDeferredLods(CallbackInfo ci) {
        tandem$restoreForwardZAndVao();
    }

    @Inject(method = "renderFadeOpaque", at = @At("RETURN"))
    private void tandem$restoreGlAfterFadeOpaque(CallbackInfo ci) {
        tandem$restoreForwardZAndVao();
    }

    @Inject(method = "renderFadeTransparent", at = @At("RETURN"))
    private void tandem$restoreGlAfterFadeTransparent(CallbackInfo ci) {
        tandem$restoreForwardZAndVao();
    }

    @Unique
    private static void tandem$restoreForwardZAndVao() {
        GlStateManager._clearDepth(1.0);
        GL11.glClearDepth(1.0);
        GlStateManager._depthFunc(GL11.GL_LEQUAL);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        BufferUploader.reset();
    }
}

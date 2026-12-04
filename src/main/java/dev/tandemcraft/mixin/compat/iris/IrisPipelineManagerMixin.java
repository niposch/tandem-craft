package dev.tandemcraft.mixin.compat.iris;

import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.render.extension.iris.IrisExtension;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prevents secondary split-screen player joins, dimension transitions, or disconnects from
 * destroying and recompiling Iris's active shader pipeline.
 * <p>
 * Iris's {@code MixinMinecraft_PipelineManagement} triggers {@code PipelineManager.destroyPipeline()}
 * whenever {@code Minecraft.setLevel()} sees a dimension different from {@code Iris.lastDimension}
 * (including {@code null -> overworld} when a secondary slot first connects). Cancelling
 * {@code destroyPipeline()} while inside a secondary {@link ContextManager} scope preserves
 * instant 0ms hot-join with active shader packs and lets {@code PipelineManager.pipelinesPerDimension}
 * retain pipelines across dimensions when players are in different dimensions simultaneously.
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.PipelineManager", remap = false)
public abstract class IrisPipelineManagerMixin {

    @Inject(method = "destroyPipeline()V", at = @At("HEAD"), cancellable = true, require = 0)
    private void tandem$guardSecondaryDestroyPipeline(CallbackInfo ci) {
        if (ContextManager.isInSecondaryContext()) {
            IrisExtension.recordGuardedSecondaryDestroy();
            ci.cancel();
        }
    }
}

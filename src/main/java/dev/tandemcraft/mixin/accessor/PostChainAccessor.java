package dev.tandemcraft.mixin.accessor;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.PostChain;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PostChain.class)
public interface PostChainAccessor {
    @Accessor("screenTarget")
    RenderTarget tandem$getScreenTarget();

    @Accessor("screenWidth")
    int tandem$getScreenWidth();

    @Accessor("screenHeight")
    int tandem$getScreenHeight();
}

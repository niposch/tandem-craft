package dev.tandemcraft.mixin.accessor;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.PostChain;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LevelRenderer.class)
public interface LevelRendererAccessor {
    @Accessor("entityEffect")
    @Nullable PostChain tandem$getEntityEffect();

    @Accessor("transparencyChain")
    @Nullable PostChain tandem$getTransparencyChain();

    @Invoker("initTransparency")
    void tandem$invokeInitTransparency();
}

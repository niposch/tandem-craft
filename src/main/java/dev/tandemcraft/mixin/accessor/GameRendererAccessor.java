package dev.tandemcraft.mixin.accessor;

import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceProvider;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Map;

@Mixin(GameRenderer.class)
public interface GameRendererAccessor {
    @Accessor("itemInHandRenderer")
    ItemInHandRenderer tandem$getItemInHandRenderer();

    @Accessor("fov")
    float tandem$getFov();

    @Accessor("shaders")
    Map<String, ShaderInstance> tandem$getShaders();

    @Accessor("blurEffect")
    @Nullable
    PostChain tandem$getBlurEffect();

    @Accessor("resourceManager")
    ResourceManager tandem$getResourceManager();

    @Invoker("loadBlurEffect")
    void tandem$loadBlurEffect(ResourceProvider resourceProvider);
}

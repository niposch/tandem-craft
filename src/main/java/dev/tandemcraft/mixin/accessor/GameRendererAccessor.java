package dev.tandemcraft.mixin.accessor;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(GameRenderer.class)
public interface GameRendererAccessor {
    @Accessor("mainCamera")
    Camera tandem$getMainCamera();

    @Accessor("mainCamera")
    @Mutable
    void tandem$setMainCamera(Camera camera);

    @Accessor("itemInHandRenderer")
    ItemInHandRenderer tandem$getItemInHandRenderer();

    @Accessor("itemInHandRenderer")
    @Mutable
    void tandem$setItemInHandRenderer(ItemInHandRenderer renderer);

    @Accessor("fov")
    float tandem$getFov();

    @Accessor("fov")
    void tandem$setFov(float fov);

    @Accessor("oldFov")
    float tandem$getOldFov();

    @Accessor("oldFov")
    void tandem$setOldFov(float oldFov);

    @Accessor("darkenWorldAmount")
    float tandem$getDarkenWorldAmount();

    @Accessor("darkenWorldAmount")
    void tandem$setDarkenWorldAmount(float amount);

    @Accessor("darkenWorldAmountO")
    float tandem$getDarkenWorldAmountO();

    @Accessor("darkenWorldAmountO")
    void tandem$setDarkenWorldAmountO(float amount);

    @Accessor("confusionAnimationTick")
    int tandem$getConfusionAnimationTick();

    @Accessor("confusionAnimationTick")
    void tandem$setConfusionAnimationTick(int tick);

    @Accessor("itemActivationItem")
    @Nullable
    ItemStack tandem$getItemActivationItem();

    @Accessor("itemActivationItem")
    void tandem$setItemActivationItem(@Nullable ItemStack stack);

    @Accessor("itemActivationTicks")
    int tandem$getItemActivationTicks();

    @Accessor("itemActivationTicks")
    void tandem$setItemActivationTicks(int ticks);

    @Invoker("tickFov")
    void tandem$tickFov();
}

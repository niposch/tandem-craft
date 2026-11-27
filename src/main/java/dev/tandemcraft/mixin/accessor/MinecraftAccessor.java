package dev.tandemcraft.mixin.accessor;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.InputType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.User;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.network.Connection;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Minecraft.class)
public interface MinecraftAccessor {
    @Accessor("user")
    @Mutable
    void tandem$setUser(User user);

    @Accessor("gameRenderer")
    @Mutable
    void tandem$setGameRenderer(GameRenderer gameRenderer);

    @Accessor("mouseHandler")
    @Mutable
    void tandem$setMouseHandler(MouseHandler mouseHandler);

    @Accessor("levelRenderer")
    @Mutable
    void tandem$setLevelRenderer(LevelRenderer levelRenderer);

    @Accessor("particleEngine")
    @Mutable
    void tandem$setParticleEngine(ParticleEngine particleEngine);

    @Accessor("gui")
    @Mutable
    void tandem$setGui(Gui gui);

    @Accessor("toast")
    @Mutable
    void tandem$setToast(ToastComponent toast);

    @Accessor("mainRenderTarget")
    @Mutable
    void tandem$setMainRenderTarget(RenderTarget renderTarget);

    @Accessor("pendingConnection")
    @Nullable
    Connection tandem$getPendingConnection();

    @Accessor("pendingConnection")
    void tandem$setPendingConnection(@Nullable Connection connection);

    @Accessor("missTime")
    int tandem$getMissTime();

    @Accessor("missTime")
    void tandem$setMissTime(int missTime);

    @Accessor("rightClickDelay")
    int tandem$getRightClickDelay();

    @Accessor("rightClickDelay")
    void tandem$setRightClickDelay(int delay);

    @Accessor("lastInputType")
    InputType tandem$getLastInputType();

    @Accessor("lastInputType")
    void tandem$setLastInputType(InputType inputType);
}

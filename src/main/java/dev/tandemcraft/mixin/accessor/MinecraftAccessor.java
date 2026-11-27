package dev.tandemcraft.mixin.accessor;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.particle.ParticleEngine;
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
    @Accessor("levelRenderer")
    @Mutable
    void tandem$setLevelRenderer(LevelRenderer levelRenderer);

    @Accessor("particleEngine")
    @Mutable
    void tandem$setParticleEngine(ParticleEngine particleEngine);

    @Accessor("gui")
    @Mutable
    void tandem$setGui(Gui gui);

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

    @org.spongepowered.asm.mixin.gen.Invoker("handleKeybinds")
    void tandem$handleKeybinds();
}

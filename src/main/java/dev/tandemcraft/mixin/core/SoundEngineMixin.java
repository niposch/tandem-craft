package dev.tandemcraft.mixin.core;

import com.mojang.blaze3d.audio.Channel;
import dev.tandemcraft.audio.SplitAudioEngine;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {
    @Redirect(
            method = "play",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/audio/Channel;setSelfPosition(Lnet/minecraft/world/phys/Vec3;)V"
            )
    )
    private void tandem$remapPositionalSound(Channel channel, Vec3 sourcePosition) {
        channel.setSelfPosition(SplitAudioEngine.get().remapSoundPosition(sourcePosition));
    }
}

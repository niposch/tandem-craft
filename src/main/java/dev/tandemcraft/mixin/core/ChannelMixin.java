package dev.tandemcraft.mixin.core;

import com.mojang.blaze3d.audio.Channel;
import dev.tandemcraft.audio.SplitAudioEngine;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Remaps positional OpenAL sound coordinates to the closest active split-screen player
 * (covers both newly played sounds and continuously moving/ticking sounds).
 */
@Mixin(Channel.class)
public abstract class ChannelMixin {
    @ModifyVariable(method = "setSelfPosition", at = @At("HEAD"), argsOnly = true)
    private Vec3 tandem$remapPositionalSound(Vec3 sourcePosition) {
        return SplitAudioEngine.get().remapSoundPosition(sourcePosition);
    }
}

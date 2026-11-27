package dev.tandemcraft.mixin.core;

import com.mojang.blaze3d.audio.Listener;
import dev.tandemcraft.audio.SplitAudioEngine;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Map;

/**
 * Deduplicates duplicate split-screen sounds across local clients and remaps positional
 * sound coordinates to the closest local player in the same dimension.
 */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {
    @Shadow
    @Final
    private Listener listener;

    @Shadow
    @Final
    private Map<SoundInstance, ChannelAccess.ChannelHandle> instanceToChannel;

    @Shadow
    @Final
    private List<TickableSoundInstance> tickingSounds;

    @Shadow
    @Final
    private List<TickableSoundInstance> queuedTickableSounds;

    @Inject(method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)V", at = @At("HEAD"), cancellable = true)
    private void tandem$deduplicatePlaySound(SoundInstance sound, CallbackInfo ci) {
        if (SplitAudioEngine.get().shouldSuppressSound(sound, this.instanceToChannel.keySet())) {
            ci.cancel();
        }
    }

    @Inject(method = "queueTickingSound(Lnet/minecraft/client/resources/sounds/TickableSoundInstance;)V", at = @At("HEAD"), cancellable = true)
    private void tandem$deduplicateTickingSound(TickableSoundInstance sound, CallbackInfo ci) {
        if (SplitAudioEngine.get().shouldSuppressTickingSound(
                sound,
                this.instanceToChannel.keySet(),
                this.tickingSounds,
                this.queuedTickableSounds
        )) {
            ci.cancel();
        }
    }

    @Redirect(
            method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)V",
            at = @At(value = "NEW", target = "(DDD)Lnet/minecraft/world/phys/Vec3;")
    )
    private Vec3 tandem$remapPlayedSoundPos(double x, double y, double z) {
        Vec3 listenerPos = this.listener != null ? this.listener.getTransform().position() : null;
        return SplitAudioEngine.get().remapSoundPosition(new Vec3(x, y, z), listenerPos);
    }

    @Redirect(
            method = "tickNonPaused()V",
            at = @At(value = "NEW", target = "(DDD)Lnet/minecraft/world/phys/Vec3;")
    )
    private Vec3 tandem$remapTickingSoundPos(double x, double y, double z) {
        Vec3 listenerPos = this.listener != null ? this.listener.getTransform().position() : null;
        return SplitAudioEngine.get().remapSoundPosition(new Vec3(x, y, z), listenerPos);
    }
}

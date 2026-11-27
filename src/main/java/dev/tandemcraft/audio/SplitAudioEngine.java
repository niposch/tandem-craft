package dev.tandemcraft.audio;

import dev.tandemcraft.session.ConnectionState;
import dev.tandemcraft.session.PlayerSlot;
import dev.tandemcraft.session.SplitSessionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Multi-listener OpenAL spatial audio adapter.
 * <p>
 * OpenAL supports one listener per context; for split-screen we remap each positional sound's
 * effective world coordinate so its distance to the primary OpenAL listener equals its distance
 * to the closest active local player in the same dimension.
 */
public final class SplitAudioEngine {
    private static final SplitAudioEngine INSTANCE = new SplitAudioEngine();

    private SplitAudioEngine() {}

    public static SplitAudioEngine get() {
        return INSTANCE;
    }

    /**
     * Remaps a sound's world position relative to the closest local player in the same dimension.
     */
    public Vec3 remapSoundPosition(Vec3 originalPos) {
        SplitSessionManager manager = SplitSessionManager.get();
        if (!manager.isSplitScreenActive()) {
            return originalPos;
        }

        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer primaryPlayer = minecraft.player;
        if (primaryPlayer == null || primaryPlayer.level() == null) {
            return originalPos;
        }

        Vec3 primaryPos = primaryPlayer.getEyePosition();
        double bestDistSq = primaryPos.distanceToSqr(originalPos);
        Vec3 bestOffset = originalPos.subtract(primaryPos);

        for (PlayerSlot secondary : manager.secondarySlots()) {
            if (secondary.connectionState() != ConnectionState.CONNECTED) continue;
            LocalPlayer secPlayer = secondary.context().player();
            if (secPlayer == null || secPlayer.level() == null) continue;
            if (!secPlayer.level().dimension().equals(primaryPlayer.level().dimension())) continue;

            Vec3 secPos = secPlayer.getEyePosition();
            double distSq = secPos.distanceToSqr(originalPos);
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                bestOffset = originalPos.subtract(secPos);
            }
        }

        return primaryPos.add(bestOffset);
    }
}

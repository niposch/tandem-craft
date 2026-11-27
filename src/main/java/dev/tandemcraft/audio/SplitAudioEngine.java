package dev.tandemcraft.audio;

import dev.tandemcraft.session.ConnectionState;
import dev.tandemcraft.session.PlayerSlot;
import dev.tandemcraft.session.SplitSessionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Multi-listener OpenAL spatial audio adapter and split-screen sound deduplicator.
 * <p>
 * 1. **Deduplication:** In single-JVM split-screen, every connected local client receives its
 *    own copy of world sound packets and ambient/looping sounds. Without deduplication, every
 *    world sound plays N× simultaneously and rapidly exhausts OpenAL's 247-voice pool.
 *    We deduplicate identical one-shot world sounds by {@code (location, source, quantizedPos)}
 *    within a short multi-client arrival window (~75ms) and deduplicate active/queued looping
 *    and ambient sounds by {@code (location, source, proximity)}.
 * 2. **Closest-Player Spatial Remapping:** OpenAL supports a single listener per context; for
 *    each positional sound we remap its effective coordinate so its offset from the active
 *    OpenAL listener matches its offset from the closest local player in the same dimension.
 */
public final class SplitAudioEngine {
    private static final SplitAudioEngine INSTANCE = new SplitAudioEngine();
    private static final long POSITIONAL_DEDUP_WINDOW_NS = 75_000_000L; // 75ms (~1.5 ticks)
    private static final long AMBIENT_DEDUP_WINDOW_NS = 150_000_000L;   // 150ms (~3 ticks)
    private static final double LOOPING_PROXIMITY_SQ = 16.0;            // 4 blocks
    private static final int MAX_RECENT_ENTRIES = 512;

    private record SoundDedupKey(ResourceLocation location, SoundSource source, long qx, long qy, long qz) {}

    private final Map<SoundDedupKey, Long> recentSounds = new HashMap<>();
    private long suppressedCount = 0;
    private long allowedCount = 0;

    private SplitAudioEngine() {}

    public static SplitAudioEngine get() {
        return INSTANCE;
    }

    public long suppressedCount() {
        return suppressedCount;
    }

    public long allowedCount() {
        return allowedCount;
    }

    public void resetDiagnostics() {
        suppressedCount = 0;
        allowedCount = 0;
        recentSounds.clear();
    }

    /**
     * Returns {@code true} if {@code sound} is a split-screen duplicate of a sound already
     * playing or just played by another local player's client.
     */
    public boolean shouldSuppressSound(
            @Nullable SoundInstance sound,
            Collection<SoundInstance> activeInstances
    ) {
        if (sound == null || !SplitSessionManager.get().isManagedInWorld()) {
            return false;
        }

        ResourceLocation loc = sound.getLocation();
        SoundSource source = sound.getSource();
        if (loc == null || source == null) {
            return false;
        }

        // 1. Looping / tickable sounds: suppress if an equivalent sound is already active
        if (sound.isLooping() || sound instanceof TickableSoundInstance) {
            if (hasMatchingActiveLoop(sound, activeInstances)) {
                suppressedCount++;
                return true;
            }
        }

        // 2. Global ambient / music / weather sounds: suppress rapid duplicates across clients
        boolean isGlobalAmbient = source == SoundSource.AMBIENT
                || source == SoundSource.MUSIC
                || source == SoundSource.WEATHER;
        if (isGlobalAmbient && hasMatchingActiveLoop(sound, activeInstances)) {
            suppressedCount++;
            return true;
        }

        boolean isPositional = !sound.isRelative()
                && sound.getAttenuation() != SoundInstance.Attenuation.NONE;

        // Allow distinct UI clicks (MASTER + relative/NONE attenuation) from different players
        if (!isPositional && !isGlobalAmbient) {
            allowedCount++;
            return false;
        }

        long now = System.nanoTime();
        long window = isGlobalAmbient ? AMBIENT_DEDUP_WINDOW_NS : POSITIONAL_DEDUP_WINDOW_NS;
        pruneExpired(now);

        SoundDedupKey key = isPositional
                ? new SoundDedupKey(loc, source, Math.round(sound.getX() * 2.0), Math.round(sound.getY() * 2.0), Math.round(sound.getZ() * 2.0))
                : new SoundDedupKey(loc, source, 0L, 0L, 0L);

        Long lastPlayed = recentSounds.get(key);
        if (lastPlayed != null && (now - lastPlayed) < window) {
            suppressedCount++;
            return true;
        }

        recentSounds.put(key, now);
        allowedCount++;
        return false;
    }

    /**
     * Deduplicates queued {@link TickableSoundInstance} instances (e.g. underwater ambience,
     * minecarts, elytra, portals) across local split-screen clients before they enter the queue.
     */
    public boolean shouldSuppressTickingSound(
            @Nullable TickableSoundInstance sound,
            Collection<SoundInstance> activeInstances,
            Collection<TickableSoundInstance> tickingSounds,
            Collection<TickableSoundInstance> queuedTickableSounds
    ) {
        if (sound == null || !SplitSessionManager.get().isManagedInWorld()) {
            return false;
        }
        if (hasMatchingActiveLoop(sound, activeInstances)
                || hasMatchingActiveLoop(sound, tickingSounds)
                || hasMatchingActiveLoop(sound, queuedTickableSounds)) {
            suppressedCount++;
            return true;
        }
        return false;
    }

    private boolean hasMatchingActiveLoop(SoundInstance candidate, Collection<? extends SoundInstance> pool) {
        if (pool == null || pool.isEmpty()) return false;
        ResourceLocation loc = candidate.getLocation();
        SoundSource source = candidate.getSource();
        boolean candidateRelative = candidate.isRelative()
                || candidate.getAttenuation() == SoundInstance.Attenuation.NONE;

        for (SoundInstance existing : pool) {
            if (existing == null || existing == candidate) continue;
            if (!loc.equals(existing.getLocation()) || source != existing.getSource()) continue;
            if (candidateRelative || existing.isRelative() || existing.getAttenuation() == SoundInstance.Attenuation.NONE) {
                return true;
            }
            double dx = existing.getX() - candidate.getX();
            double dy = existing.getY() - candidate.getY();
            double dz = existing.getZ() - candidate.getZ();
            if ((dx * dx + dy * dy + dz * dz) <= LOOPING_PROXIMITY_SQ) {
                return true;
            }
        }
        return false;
    }

    private void pruneExpired(long now) {
        if (recentSounds.size() < 64) {
            return;
        }
        Iterator<Map.Entry<SoundDedupKey, Long>> it = recentSounds.entrySet().iterator();
        while (it.hasNext()) {
            if ((now - it.next().getValue()) > AMBIENT_DEDUP_WINDOW_NS) {
                it.remove();
            }
        }
        if (recentSounds.size() > MAX_RECENT_ENTRIES) {
            recentSounds.clear();
        }
    }

    /**
     * Remaps a positional sound's world coordinate relative to the closest active local player
     * in the same dimension, anchored to the live OpenAL listener position.
     */
    public Vec3 remapSoundPosition(Vec3 originalPos, @Nullable Vec3 listenerPos) {
        SplitSessionManager manager = SplitSessionManager.get();
        if (!manager.isSplitScreenActive()) {
            return originalPos;
        }

        Minecraft minecraft = Minecraft.getInstance();
        PlayerSlot primarySlot = manager.primarySlot();
        LocalPlayer primaryPlayer = primarySlot.context().player() != null
                ? primarySlot.context().player()
                : minecraft.player;
        if (primaryPlayer == null || primaryPlayer.level() == null) {
            return originalPos;
        }

        Vec3 anchor = listenerPos != null ? listenerPos : primaryPlayer.getEyePosition();
        double bestDistSq = primaryPlayer.getEyePosition().distanceToSqr(originalPos);
        Vec3 bestOffset = originalPos.subtract(primaryPlayer.getEyePosition());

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

        return anchor.add(bestOffset);
    }

    public Vec3 remapSoundPosition(Vec3 originalPos) {
        return remapSoundPosition(originalPos, null);
    }
}

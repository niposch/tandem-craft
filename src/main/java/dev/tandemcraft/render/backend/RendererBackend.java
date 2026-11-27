package dev.tandemcraft.render.backend;

import dev.tandemcraft.session.PlayerSlot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import org.jetbrains.annotations.Nullable;

/**
 * Pluggable terrain/world renderer backend abstraction.
 * Milestone 1 ships {@link dev.tandemcraft.render.backend.sodium.SodiumRendererBackend} as the primary target
 * alongside a minimal {@link VanillaRendererBackend} fallback.
 */
public interface RendererBackend {
    String id();

    String displayName();

    int priority();

    boolean isAvailable();

    /**
     * Creates an isolated {@link LevelRenderer} for a secondary local player slot.
     */
    LevelRenderer createLevelRenderer(Minecraft minecraft, PlayerSlot slot);

    /**
     * Invoked when a player slot transitions to a new {@link ClientLevel} (including dimension changes).
     */
    void onLevelChanged(PlayerSlot slot, @Nullable ClientLevel newLevel);

    /**
     * Propagates chunk/renderer reloads (e.g. render distance or graphics change) to all secondary slots.
     */
    void onReloadAll();

    /**
     * Releases any backend-owned GPU resources for a slot when it disconnects or is removed.
     */
    void onPlayerDisposed(PlayerSlot slot);
}

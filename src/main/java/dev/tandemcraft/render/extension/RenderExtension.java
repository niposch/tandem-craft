package dev.tandemcraft.render.extension;

import dev.tandemcraft.session.PlayerSlot;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import org.jetbrains.annotations.Nullable;

/**
 * Pluggable rendering extension hook for layered render mods such as
 * Distant Horizons (Milestone 2) and Iris Shaders (future).
 */
public interface RenderExtension {
    String id();

    boolean isAvailable();

    default void beforeViewportWorldRender(PlayerSlot slot, DeltaTracker deltaTracker) {}

    default void afterViewportWorldRender(PlayerSlot slot, DeltaTracker deltaTracker) {}

    default void onPlayerLevelChanged(PlayerSlot slot, @Nullable ClientLevel newLevel) {}

    default void onPlayerDisposed(PlayerSlot slot) {}
}

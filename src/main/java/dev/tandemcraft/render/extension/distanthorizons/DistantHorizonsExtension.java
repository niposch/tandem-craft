package dev.tandemcraft.render.extension.distanthorizons;

import dev.tandemcraft.render.extension.RenderExtension;
import dev.tandemcraft.session.PlayerSlot;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Optional {@link RenderExtension} for Distant Horizons 3.x.
 * <p>
 * Keeps zero direct bytecode references to Distant Horizons classes so it can be safely
 * instantiated and probed by {@link dev.tandemcraft.render.backend.RendererRegistry} when
 * Distant Horizons is not installed. All DH-typed operations are isolated in
 * {@link DistantHorizonsBridge}.
 */
public final class DistantHorizonsExtension implements RenderExtension {
    private static final Logger LOGGER = LoggerFactory.getLogger("TandemCraft/DH");
    private static final AtomicInteger GUARDED_SECONDARY_DISCONNECTS = new AtomicInteger();

    private final boolean available;

    public DistantHorizonsExtension() {
        ClassLoader loader = getClass().getClassLoader();
        this.available = loader != null
                && loader.getResource("com/seibel/distanthorizons/core/api/internal/ClientApi.class") != null
                && loader.getResource("com/seibel/distanthorizons/core/level/ClientLevelModule.class") != null;
        if (this.available) {
            LOGGER.info("Distant Horizons detected; enabling optional split-screen LOD isolation extension");
        }
    }

    @Override
    public String id() {
        return "distant_horizons";
    }

    @Override
    public boolean isAvailable() {
        return available;
    }

    @Override
    public void beforeViewportWorldRender(PlayerSlot slot, DeltaTracker deltaTracker) {
        if (!available) return;
        DistantHorizonsBridge.beforeViewportWorldRender(slot);
    }

    @Override
    public void afterViewportWorldRender(PlayerSlot slot, DeltaTracker deltaTracker) {
        if (!available) return;
        DistantHorizonsBridge.afterViewportWorldRender(slot);
    }

    @Override
    public void onPlayerLevelChanged(PlayerSlot slot, @Nullable ClientLevel newLevel) {
        if (!available) return;
        DistantHorizonsBridge.onPlayerLevelChanged(slot, newLevel);
    }

    @Override
    public void onPlayerDisposed(PlayerSlot slot) {
        if (!available) return;
        DistantHorizonsBridge.onPlayerDisposed(slot);
    }

    public static void recordGuardedSecondaryDisconnect() {
        GUARDED_SECONDARY_DISCONNECTS.incrementAndGet();
    }

    public static int guardedSecondaryDisconnects() {
        return GUARDED_SECONDARY_DISCONNECTS.get();
    }

    public static void resetDiagnostics() {
        GUARDED_SECONDARY_DISCONNECTS.set(0);
    }
}

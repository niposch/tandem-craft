package dev.tandemcraft.render.extension.iris;

import dev.tandemcraft.render.extension.RenderExtension;
import dev.tandemcraft.session.PlayerSlot;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Optional {@link RenderExtension} for Iris Shaders (1.8+).
 * <p>
 * Keeps zero compile-time or runtime hard dependencies on Iris classes; all Iris reflection
 * handles and per-slot GPU/temporal state isolation live in {@link IrisBridge}.
 */
public final class IrisExtension implements RenderExtension {
    private static final Logger LOGGER = LoggerFactory.getLogger("TandemCraft/Iris");
    private static final AtomicInteger GUARDED_SECONDARY_DESTROYS = new AtomicInteger();

    private final boolean available;

    public IrisExtension() {
        ClassLoader loader = getClass().getClassLoader();
        this.available = loader != null
                && loader.getResource("net/irisshaders/iris/Iris.class") != null
                && loader.getResource("net/irisshaders/iris/pipeline/PipelineManager.class") != null;
        if (this.available) {
            LOGGER.info("Iris Shaders detected; enabling optional split-screen shader isolation extension");
        }
    }

    @Override
    public String id() {
        return "iris";
    }

    @Override
    public boolean isAvailable() {
        return available;
    }

    @Override
    public void beforeViewportWorldRender(PlayerSlot slot, DeltaTracker deltaTracker) {
        if (!available) return;
        IrisBridge.beforeViewportWorldRender(slot);
    }

    @Override
    public void afterViewportWorldRender(PlayerSlot slot, DeltaTracker deltaTracker) {
        if (!available) return;
        IrisBridge.afterViewportWorldRender(slot);
    }

    @Override
    public void onPlayerLevelChanged(PlayerSlot slot, @Nullable ClientLevel newLevel) {
        if (!available) return;
        IrisBridge.onPlayerLevelChanged(slot, newLevel);
    }

    @Override
    public void onPlayerDisposed(PlayerSlot slot) {
        if (!available) return;
        IrisBridge.onPlayerDisposed(slot);
    }

    public static void recordGuardedSecondaryDestroy() {
        GUARDED_SECONDARY_DESTROYS.incrementAndGet();
    }

    public static int guardedSecondaryDestroys() {
        return GUARDED_SECONDARY_DESTROYS.get();
    }

    public static void resetDiagnostics() {
        GUARDED_SECONDARY_DESTROYS.set(0);
    }
}

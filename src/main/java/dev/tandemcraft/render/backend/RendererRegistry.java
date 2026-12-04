package dev.tandemcraft.render.backend;

import dev.tandemcraft.render.backend.sodium.SodiumRendererBackend;
import dev.tandemcraft.render.extension.RenderExtension;
import dev.tandemcraft.render.extension.distanthorizons.DistantHorizonsExtension;
import dev.tandemcraft.render.extension.iris.IrisExtension;
import dev.tandemcraft.session.PlayerSlot;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Registry selecting the active {@link RendererBackend} (Sodium 0.8 preferred, Vanilla fallback)
 * and broadcasting viewport lifecycle events to any installed {@link RenderExtension}s.
 */
public final class RendererRegistry {
    private static final Logger LOGGER = LoggerFactory.getLogger("TandemCraft/Render");
    private static final RendererRegistry INSTANCE = new RendererRegistry();

    private final List<RendererBackend> backends = new ArrayList<>();
    private final List<RenderExtension> extensions = new ArrayList<>();
    private RendererBackend activeBackend;

    private RendererRegistry() {
        backends.add(new VanillaRendererBackend());
        backends.add(new SodiumRendererBackend());
        selectBestBackend();
        registerExtension(new DistantHorizonsExtension());
        registerExtension(new IrisExtension());
    }

    public static RendererRegistry get() {
        return INSTANCE;
    }

    public void registerBackend(RendererBackend backend) {
        backends.add(backend);
        selectBestBackend();
    }

    public void registerExtension(RenderExtension extension) {
        if (extension.isAvailable()) {
            extensions.add(extension);
            LOGGER.info("Registered RenderExtension: {}", extension.id());
        }
    }

    private void selectBestBackend() {
        activeBackend = backends.stream()
                .filter(RendererBackend::isAvailable)
                .max(Comparator.comparingInt(RendererBackend::priority))
                .orElseGet(VanillaRendererBackend::new);
        LOGGER.info("Active Tandem Craft renderer backend: {} ({})", activeBackend.displayName(), activeBackend.id());
    }

    public RendererBackend activeBackend() {
        return activeBackend;
    }

    public List<RenderExtension> extensions() {
        return List.copyOf(extensions);
    }

    public void notifyBeforeViewportWorldRender(PlayerSlot slot, DeltaTracker deltaTracker) {
        for (RenderExtension ext : extensions) {
            ext.beforeViewportWorldRender(slot, deltaTracker);
        }
    }

    public void notifyAfterViewportWorldRender(PlayerSlot slot, DeltaTracker deltaTracker) {
        for (RenderExtension ext : extensions) {
            ext.afterViewportWorldRender(slot, deltaTracker);
        }
    }

    public void notifyLevelChanged(PlayerSlot slot, @Nullable ClientLevel newLevel) {
        activeBackend.onLevelChanged(slot, newLevel);
        notifyExtensionsLevelChanged(slot, newLevel);
    }

    public void notifyExtensionsLevelChanged(PlayerSlot slot, @Nullable ClientLevel newLevel) {
        for (RenderExtension ext : extensions) {
            ext.onPlayerLevelChanged(slot, newLevel);
        }
    }

    public void notifyPlayerDisposed(PlayerSlot slot) {
        activeBackend.onPlayerDisposed(slot);
        for (RenderExtension ext : extensions) {
            ext.onPlayerDisposed(slot);
        }
    }
}

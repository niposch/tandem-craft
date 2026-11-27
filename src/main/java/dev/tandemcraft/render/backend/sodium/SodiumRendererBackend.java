package dev.tandemcraft.render.backend.sodium;

import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.render.backend.RendererBackend;
import dev.tandemcraft.session.PlayerSlot;
import dev.tandemcraft.session.SplitSessionManager;
import net.caffeinemc.mods.sodium.client.gl.device.RenderDevice;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.world.LevelRendererExtension;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Primary Milestone 1 renderer backend targeting Sodium 0.8.x on NeoForge 1.21.1.
 * <p>
 * Leverages Sodium 0.8's instance-scoped architecture: each {@link LevelRenderer} owns its own
 * {@link SodiumWorldRenderer} (via {@link LevelRendererExtension#sodium$getWorldRenderer()}) and
 * each {@link ClientLevel} owns its own {@code ChunkTracker}. Swapping {@code Minecraft.levelRenderer}
 * and {@code Minecraft.level} inside {@link ContextManager} gives every split-screen player an isolated
 * {@code RenderSectionManager}, occlusion culler, and smooth camera continuity without rebuilding chunk
 * graphs every frame.
 */
public final class SodiumRendererBackend implements RendererBackend {
    private static final Logger LOGGER = LoggerFactory.getLogger("TandemCraft/Sodium");

    @Override
    public String id() {
        return "sodium";
    }

    @Override
    public String displayName() {
        return "Sodium 0.8";
    }

    @Override
    public int priority() {
        return 100;
    }

    @Override
    public boolean isAvailable() {
        ClassLoader loader = getClass().getClassLoader();
        return loader != null
                && loader.getResource("net/caffeinemc/mods/sodium/client/render/SodiumWorldRenderer.class") != null;
    }

    @Override
    public LevelRenderer createLevelRenderer(Minecraft minecraft, PlayerSlot slot) {
        LevelRenderer renderer = new LevelRenderer(
                minecraft,
                minecraft.getEntityRenderDispatcher(),
                minecraft.getBlockEntityRenderDispatcher(),
                minecraft.renderBuffers()
        );
        SodiumWorldRenderer sodiumRenderer = extractSodiumRenderer(renderer);
        if (sodiumRenderer != null) {
            LOGGER.info("Created isolated SodiumWorldRenderer for split-screen slot {}", slot.playerNumber());
        } else {
            LOGGER.warn("LevelRenderer for slot {} did not expose LevelRendererExtension", slot.playerNumber());
        }
        return renderer;
    }

    @Override
    public void onLevelChanged(PlayerSlot slot, @Nullable ClientLevel newLevel) {
        LevelRenderer lr = slot.context().levelRenderer();
        if (lr == null) return;
        try (ContextManager.Scope ignored = ContextManager.push(slot, false)) {
            lr.setLevel(newLevel);
            SodiumWorldRenderer sodiumRenderer = extractSodiumRenderer(lr);
            if (sodiumRenderer != null) {
                sodiumRenderer.setLevel(newLevel);
            }
        }
    }

    @Override
    public void onReloadAll() {
        for (PlayerSlot slot : SplitSessionManager.get().secondarySlots()) {
            LevelRenderer lr = slot.context().levelRenderer();
            if (lr == null) continue;
            try (ContextManager.Scope ignored = ContextManager.push(slot, false)) {
                SodiumWorldRenderer sodiumRenderer = extractSodiumRenderer(lr);
                if (sodiumRenderer != null) {
                    sodiumRenderer.reload();
                } else {
                    lr.allChanged();
                }
            } catch (Throwable t) {
                LOGGER.error("Failed to reload SodiumWorldRenderer for slot {}", slot.playerNumber(), t);
            }
        }
    }

    @Override
    public void onPlayerDisposed(PlayerSlot slot) {
        LevelRenderer lr = slot.context().levelRenderer();
        if (lr == null) return;
        try {
            SodiumWorldRenderer sodiumRenderer = extractSodiumRenderer(lr);
            if (sodiumRenderer != null) {
                RenderDevice.enterManagedCode();
                try {
                    sodiumRenderer.setLevel(null);
                } finally {
                    RenderDevice.exitManagedCode();
                }
                LOGGER.debug("Released SodiumWorldRenderer GPU buffers for slot {}", slot.playerNumber());
            }
        } catch (Throwable t) {
            LOGGER.warn("Error while disposing SodiumWorldRenderer for slot {}", slot.playerNumber(), t);
        }
    }

    public static @Nullable SodiumWorldRenderer extractSodiumRenderer(@Nullable LevelRenderer levelRenderer) {
        if (levelRenderer instanceof LevelRendererExtension ext) {
            return ext.sodium$getWorldRenderer();
        }
        return null;
    }
}

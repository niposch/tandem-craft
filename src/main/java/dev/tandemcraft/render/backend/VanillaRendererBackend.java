package dev.tandemcraft.render.backend;

import dev.tandemcraft.session.PlayerSlot;
import dev.tandemcraft.session.SplitSessionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import org.jetbrains.annotations.Nullable;

/**
 * Minimal vanilla {@link LevelRenderer} backend fallback when Sodium is not present.
 */
public final class VanillaRendererBackend implements RendererBackend {
    @Override
    public String id() {
        return "vanilla";
    }

    @Override
    public String displayName() {
        return "Vanilla (Fallback)";
    }

    @Override
    public int priority() {
        return 0;
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public LevelRenderer createLevelRenderer(Minecraft minecraft, PlayerSlot slot) {
        return new LevelRenderer(
                minecraft,
                minecraft.getEntityRenderDispatcher(),
                minecraft.getBlockEntityRenderDispatcher(),
                minecraft.renderBuffers()
        );
    }

    @Override
    public void onLevelChanged(PlayerSlot slot, @Nullable ClientLevel newLevel) {
        if (slot.context().levelRenderer() != null) {
            slot.context().levelRenderer().setLevel(newLevel);
        }
    }

    @Override
    public void onReloadAll() {
        for (PlayerSlot slot : SplitSessionManager.get().secondarySlots()) {
            if (slot.context().levelRenderer() != null) {
                slot.context().levelRenderer().allChanged();
            }
        }
    }

    @Override
    public void onPlayerDisposed(PlayerSlot slot) {
        if (slot.context().levelRenderer() != null) {
            slot.context().levelRenderer().setLevel(null);
        }
    }
}

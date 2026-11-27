package dev.tandemcraft;

import com.mojang.blaze3d.platform.InputConstants;
import dev.tandemcraft.render.SplitRenderOrchestrator;
import dev.tandemcraft.render.backend.RendererRegistry;
import dev.tandemcraft.session.SplitSessionManager;
import dev.tandemcraft.ui.DropInOverlay;
import dev.tandemcraft.ui.SplitScreenHubScreen;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tandem Craft mod entrypoint (NeoForge 1.21.1).
 * Keeps platform wiring minimal so future Fabric / multi-version targets stay clean.
 */
@Mod(value = TandemCraft.MOD_ID, dist = Dist.CLIENT)
public final class TandemCraft {
    public static final String MOD_ID = "tandemcraft";
    public static final Logger LOGGER = LoggerFactory.getLogger("TandemCraft");

    public static final KeyMapping OPEN_HUB_KEY = new KeyMapping(
            "tandemcraft.key.open_hub",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_F8,
            "tandemcraft.key.category"
    );

    public static final KeyMapping CYCLE_LAYOUT_KEY = new KeyMapping(
            "tandemcraft.key.cycle_layout",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_F9,
            "tandemcraft.key.category"
    );

    public TandemCraft(IEventBus modEventBus) {
        LOGGER.info("Initializing Tandem Craft (active renderer backend: {})",
                RendererRegistry.get().activeBackend().displayName());

        modEventBus.addListener(this::onRegisterKeyMappings);
        NeoForge.EVENT_BUS.addListener(this::onClientTickPost);
        NeoForge.EVENT_BUS.addListener(this::onRenderGuiPost);
        NeoForge.EVENT_BUS.addListener(this::onScreenRenderPost);
    }

    private void onRenderGuiPost(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null
                || SplitRenderOrchestrator.get().isRenderingSplitFrame()
                || SplitSessionManager.get().isSplitScreenActive()) {
            return;
        }
        DropInOverlay.render(event.getGuiGraphics());
    }

    private void onScreenRenderPost(ScreenEvent.Render.Post event) {
        if (SplitRenderOrchestrator.get().isRenderingSplitFrame()
                || SplitSessionManager.get().isSplitScreenActive()) {
            return;
        }
        DropInOverlay.render(event.getGuiGraphics());
    }

    private void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(OPEN_HUB_KEY);
        event.register(CYCLE_LAYOUT_KEY);
    }

    private void onClientTickPost(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        while (OPEN_HUB_KEY.consumeClick()) {
            if (!(mc.screen instanceof SplitScreenHubScreen)) {
                mc.setScreen(new SplitScreenHubScreen(mc.screen));
            }
        }
        while (CYCLE_LAYOUT_KEY.consumeClick()) {
            TandemConfig.get().cycleLayoutMode();
            SplitSessionManager.get().recomputeLayout();
        }
    }
}

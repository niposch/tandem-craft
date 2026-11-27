package dev.tandemcraft.input;

import dev.isxander.controlify.api.multiplayer.ControlifyMultiplayerApi;
import dev.isxander.controlify.api.multiplayer.ControlifyPlayerSession;
import dev.isxander.controlify.controller.ControllerEntity;
import net.minecraft.client.gui.GuiGraphics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Soft-dependency bridge into the Controlify fork's {@link ControlifyMultiplayerApi}.
 * Keeps Controlify class loading isolated behind {@link #isAvailable()} so Tandem Craft
 * still boots cleanly if Controlify is absent.
 */
public final class ControlifyBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("TandemCraft/Controlify");
    private static Boolean available = null;

    private ControlifyBridge() {}

    public static boolean isAvailable() {
        if (available == null) {
            try {
                Class.forName("dev.isxander.controlify.api.multiplayer.ControlifyMultiplayerApi");
                available = true;
            } catch (Throwable t) {
                LOGGER.warn("Controlify multiplayer API not found; controller split-screen disabled.");
                available = false;
            }
        }
        return available;
    }

    public static boolean isMultiplayerMode() {
        if (!isAvailable()) return false;
        return Impl.isMultiplayerMode();
    }

    public static void setMultiplayerMode(boolean enabled) {
        if (!isAvailable()) return;
        Impl.setMultiplayerMode(enabled);
    }

    public static void setPrimaryUsesKeyboardMouse(boolean kbOnly) {
        if (!isAvailable()) return;
        Impl.setPrimaryUsesKeyboardMouse(kbOnly);
    }

    public static List<InputDevice.ControlifyController> getConnectedControllers() {
        if (!isAvailable()) return List.of();
        return Impl.getConnectedControllers();
    }

    public static List<InputDevice.ControlifyController> getUnclaimedControllers() {
        if (!isAvailable()) return List.of();
        return Impl.getUnclaimedControllers();
    }

    public static Optional<InputDevice.ControlifyController> pollDropInController() {
        if (!isAvailable()) return Optional.empty();
        return Impl.pollDropInController();
    }

    /**
     * Returns all unclaimed Controlify controllers that currently have their Pause/Start
     * button held down on this tick.
     */
    public static List<InputDevice.ControlifyController> getUnclaimedControllersHoldingDropIn() {
        if (!isAvailable()) return List.of();
        return Impl.getUnclaimedControllersHoldingDropIn();
    }

    /**
     * Returns Controlify's currently active single-player controller if Controlify is in
     * controller/mixed input mode, or empty when in keyboard+mouse mode or managed split-screen.
     */
    public static Optional<InputDevice.ControlifyController> getActiveSinglePlayerController() {
        if (!isAvailable()) return Optional.empty();
        return Impl.getActiveSinglePlayerController();
    }

    public static boolean claimController(String controllerUid, String slotId) {
        if (!isAvailable()) return false;
        return Impl.claimController(controllerUid, slotId);
    }

    public static void releaseController(String controllerUid) {
        if (!isAvailable()) return;
        Impl.releaseController(controllerUid);
    }

    public static void releaseAllForSlot(String slotId) {
        if (!isAvailable()) return;
        Impl.releaseAllForSlot(slotId);
    }

    public static Object createSession(String slotId, String controllerUid, boolean allowKeyboardFallback) {
        if (!isAvailable()) return null;
        return Impl.createSession(slotId, controllerUid, allowKeyboardFallback);
    }

    public static AutoCloseable pushSession(Object sessionObj) {
        if (!isAvailable()) {
            return () -> {};
        }
        return Impl.pushSession(sessionObj);
    }

    public static void tickSession(Object sessionObj, boolean outOfFocus) {
        if (!isAvailable() || sessionObj == null) return;
        Impl.tickSession(sessionObj, outOfFocus);
    }

    public static void pollFrame() {
        if (!isAvailable()) return;
        Impl.pollFrame();
    }

    public static void processSessionLook(Object sessionObj, float deltaTicks) {
        if (!isAvailable() || sessionObj == null) return;
        Impl.processSessionLook(sessionObj, deltaTicks);
    }

    public static void renderSessionScreenOverlay(Object sessionObj, GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (!isAvailable() || sessionObj == null) return;
        Impl.renderSessionScreenOverlay(sessionObj, graphics, mouseX, mouseY, partialTick);
    }

    public static void renderSessionHudGuide(Object sessionObj, GuiGraphics graphics, float partialTick) {
        if (!isAvailable() || sessionObj == null) return;
        Impl.renderSessionHudGuide(sessionObj, graphics, partialTick);
    }

    public static InputDevice.ControlifyController registerVirtualController(String uid, String displayName) {
        if (!isAvailable()) return null;
        return Impl.registerVirtualController(uid, displayName);
    }

    public static void pushVirtualControllerState(
            String uid,
            java.util.Set<String> pressedButtons,
            java.util.Map<String, Float> axes
    ) {
        if (!isAvailable()) return;
        Impl.pushVirtualControllerState(uid, pressedButtons, axes);
    }

    public static void pushVirtualControllerFrameState(
            String uid,
            java.util.Set<String> pressedButtons,
            java.util.Map<String, Float> axes
    ) {
        if (!isAvailable()) return;
        Impl.pushVirtualControllerFrameState(uid, pressedButtons, axes);
    }

    public static void unregisterVirtualController(String uid) {
        if (!isAvailable()) return;
        Impl.unregisterVirtualController(uid);
    }

    public static boolean isVirtualMouseEnabled(Object sessionObj) {
        if (!isAvailable() || sessionObj == null) return false;
        return Impl.isVirtualMouseEnabled(sessionObj);
    }

    public static boolean isPrimaryInKeyboardMouseMode() {
        if (!isAvailable()) return true;
        return Impl.isPrimaryInKeyboardMouseMode();
    }

    private static final class Impl {
        static boolean isMultiplayerMode() {
            return ControlifyMultiplayerApi.get().isMultiplayerMode();
        }

        static void setMultiplayerMode(boolean enabled) {
            ControlifyMultiplayerApi.get().setMultiplayerMode(enabled);
        }

        static void setPrimaryUsesKeyboardMouse(boolean kbOnly) {
            ControlifyMultiplayerApi.get().setPrimaryUsesKeyboardMouse(kbOnly);
        }

        static List<InputDevice.ControlifyController> getConnectedControllers() {
            List<ControllerEntity> list = ControlifyMultiplayerApi.get().getConnectedControllers();
            List<InputDevice.ControlifyController> result = new ArrayList<>(list.size());
            for (ControllerEntity c : list) {
                result.add(new InputDevice.ControlifyController(c.uid(), c.name()));
            }
            return result;
        }

        static List<InputDevice.ControlifyController> getUnclaimedControllers() {
            List<ControllerEntity> list = ControlifyMultiplayerApi.get().getUnclaimedControllers();
            List<InputDevice.ControlifyController> result = new ArrayList<>(list.size());
            for (ControllerEntity c : list) {
                result.add(new InputDevice.ControlifyController(c.uid(), c.name()));
            }
            return result;
        }

        static Optional<InputDevice.ControlifyController> pollDropInController() {
            ControlifyMultiplayerApi api = ControlifyMultiplayerApi.get();
            for (ControllerEntity c : api.getUnclaimedControllers()) {
                if (api.isDropInButtonJustPressed(c)) {
                    return Optional.of(new InputDevice.ControlifyController(c.uid(), c.name()));
                }
            }
            return Optional.empty();
        }

        static List<InputDevice.ControlifyController> getUnclaimedControllersHoldingDropIn() {
            ControlifyMultiplayerApi api = ControlifyMultiplayerApi.get();
            List<InputDevice.ControlifyController> holding = new ArrayList<>();
            for (ControllerEntity c : api.getUnclaimedControllers()) {
                // Read raw physical START button directly (not context-gated ControlifyBindings.PAUSE)
                // so Hold-START drop-in works reliably even when a screen (e.g. PauseScreen) is open.
                boolean startHeld = c.input()
                        .map(i -> i.rawStateNow().isButtonDown(dev.isxander.controlify.controller.input.GamepadInputs.START_BUTTON)
                                || i.rawLiveStateNow().isButtonDown(dev.isxander.controlify.controller.input.GamepadInputs.START_BUTTON))
                        .orElse(false);
                if (startHeld) {
                    holding.add(new InputDevice.ControlifyController(c.uid(), c.name()));
                }
            }
            return holding;
        }

        static Optional<InputDevice.ControlifyController> getActiveSinglePlayerController() {
            var api = dev.isxander.controlify.api.ControlifyApi.get();
            if (!api.currentInputMode().isController()) {
                return Optional.empty();
            }
            return api.getCurrentController()
                    .map(c -> new InputDevice.ControlifyController(c.uid(), c.name()));
        }

        static boolean claimController(String controllerUid, String slotId) {
            return ControlifyMultiplayerApi.get().claimController(controllerUid, slotId);
        }

        static void releaseController(String controllerUid) {
            ControlifyMultiplayerApi.get().releaseController(controllerUid);
        }

        static void releaseAllForSlot(String slotId) {
            ControlifyMultiplayerApi.get().releaseAllControllers(slotId);
        }

        static Object createSession(String slotId, String controllerUid, boolean allowKeyboardFallback) {
            ControlifyMultiplayerApi api = ControlifyMultiplayerApi.get();
            ControllerEntity entity = null;
            if (controllerUid != null) {
                for (ControllerEntity c : api.getConnectedControllers()) {
                    if (c.uid().equals(controllerUid)) {
                        entity = c;
                        break;
                    }
                }
            }
            return api.createSession(slotId, entity, allowKeyboardFallback);
        }

        static AutoCloseable pushSession(Object sessionObj) {
            return ControlifyMultiplayerApi.get().pushSession((ControlifyPlayerSession) sessionObj);
        }

        static void tickSession(Object sessionObj, boolean outOfFocus) {
            ControlifyMultiplayerApi.get().tickSession((ControlifyPlayerSession) sessionObj, outOfFocus);
        }

        static void pollFrame() {
            ControlifyMultiplayerApi.get().pollFrame();
        }

        static void processSessionLook(Object sessionObj, float deltaTicks) {
            ControlifyMultiplayerApi.get().processSessionLook((ControlifyPlayerSession) sessionObj, deltaTicks);
        }

        static void renderSessionScreenOverlay(Object sessionObj, GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            ControlifyMultiplayerApi.get().renderSessionScreenOverlay((ControlifyPlayerSession) sessionObj, graphics, mouseX, mouseY, partialTick);
        }

        static void renderSessionHudGuide(Object sessionObj, GuiGraphics graphics, float partialTick) {
            ControlifyMultiplayerApi.get().renderSessionHudGuide((ControlifyPlayerSession) sessionObj, graphics, partialTick);
        }

        static InputDevice.ControlifyController registerVirtualController(String uid, String displayName) {
            ControllerEntity entity = ControlifyMultiplayerApi.get().registerVirtualController(uid, displayName);
            return new InputDevice.ControlifyController(entity.uid(), entity.name());
        }

        static void pushVirtualControllerState(
                String uid,
                java.util.Set<String> pressedButtons,
                java.util.Map<String, Float> axes
        ) {
            ControlifyMultiplayerApi.get().pushVirtualControllerState(uid, pressedButtons, axes);
        }

        static void pushVirtualControllerFrameState(
                String uid,
                java.util.Set<String> pressedButtons,
                java.util.Map<String, Float> axes
        ) {
            ControlifyMultiplayerApi.get().pushVirtualControllerFrameState(uid, pressedButtons, axes);
        }

        static void unregisterVirtualController(String uid) {
            ControlifyMultiplayerApi.get().unregisterVirtualController(uid);
        }

        static boolean isVirtualMouseEnabled(Object sessionObj) {
            return ((ControlifyPlayerSession) sessionObj).virtualMouseHandler().isVirtualMouseEnabled();
        }

        static boolean isPrimaryInKeyboardMouseMode() {
            var api = dev.isxander.controlify.api.ControlifyApi.get();
            return api.getCurrentController().isEmpty() && !api.currentInputMode().isController();
        }
    }
}

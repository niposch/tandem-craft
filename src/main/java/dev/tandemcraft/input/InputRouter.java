package dev.tandemcraft.input;

import dev.tandemcraft.TandemConfig;
import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.session.ConnectionState;
import dev.tandemcraft.session.PlayerSlot;
import dev.tandemcraft.session.SplitSessionManager;
import dev.tandemcraft.testing.IntegrationTestMode;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;

/**
 * Routes inputs across local player slots:
 * - Keyboard + Mouse (GLFW) routes strictly to the slot owning {@link InputDevice.KeyboardMouse}.
 * - Controlify controllers tick inside each slot's {@link ContextManager} scope.
 * - Unclaimed controllers are polled for the Drop-In Quick Join trigger ({@code START}).
 */
public final class InputRouter {
    private static final Logger LOGGER = LoggerFactory.getLogger("TandemCraft/Input");
    private static final InputRouter INSTANCE = new InputRouter();

    private InputRouter() {}

    public static InputRouter get() {
        return INSTANCE;
    }

    /**
     * Called once per client tick to poll drop-in controllers and tick secondary player inputs.
     */
    public void tickInputs(Minecraft minecraft) {
        SplitSessionManager manager = SplitSessionManager.get();

        // 1. Poll unclaimed Controlify controllers for Drop-In Quick Join
        if (TandemConfig.get().dropInWithStartEnabled()
                && manager.playerCount() < TandemConfig.get().maxPlayers()
                && minecraft.level != null) {
            Optional<InputDevice.ControlifyController> dropIn = ControlifyBridge.pollDropInController();
            if (dropIn.isPresent()) {
                InputDevice.ControlifyController controller = dropIn.get();
                LOGGER.info("Drop-in Start detected on controller '{}' — adding secondary player!", controller.displayName());
                manager.addSecondaryPlayer(null, controller);
            }
        }

        // 2. Tick Controlify sessions for all connected secondary players inside their ContextScope
        boolean outOfFocus = !IntegrationTestMode.isEnabled() && !minecraft.isWindowActive();
        for (PlayerSlot secondary : manager.secondarySlots()) {
            if (secondary.connectionState() != ConnectionState.CONNECTED) continue;
            Object controlifySession = secondary.context().controlifySession();
            if (controlifySession == null) continue;

            try (ContextManager.Scope ignored = ContextManager.push(secondary, true)) {
                ControlifyBridge.tickSession(controlifySession, outOfFocus);
            } catch (Throwable t) {
                LOGGER.error("Error ticking Controlify session for slot {}", secondary.playerNumber(), t);
            }
        }
    }

    /**
     * Applies per-frame smooth camera look (right stick / gyro / touchpad) for secondary players.
     */
    public void processSecondaryLook(float deltaTicks) {
        for (PlayerSlot secondary : SplitSessionManager.get().secondarySlots()) {
            if (secondary.connectionState() != ConnectionState.CONNECTED || !secondary.isInWorld()) continue;
            Object controlifySession = secondary.context().controlifySession();
            if (controlifySession == null) continue;

            try (ContextManager.Scope ignored = ContextManager.push(secondary, false)) {
                ControlifyBridge.processSessionLook(controlifySession, deltaTicks);
            } catch (Throwable t) {
                LOGGER.error("Error processing look input for slot {}", secondary.playerNumber(), t);
            }
        }
    }

    /**
     * Returns true if global GLFW keyboard/mouse events should be delivered to the currently
     * active Minecraft context (i.e. Primary owns KeyboardMouse or split-screen is inactive).
     */
    public boolean shouldAcceptPrimaryGlfwInput() {
        SplitSessionManager manager = SplitSessionManager.get();
        if (!manager.isSplitScreenActive()) {
            return true;
        }
        PlayerSlot owner = manager.keyboardMouseOwner();
        return owner == null || owner.isPrimary();
    }
}

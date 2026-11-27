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
 * Unified per-slot input router for all local split-screen players (Slots 0..3):
 * - Enforces Controlify's managed two-phase multiplayer invariant every tick.
 * - Routes GLFW Keyboard + Mouse strictly to the slot owning {@link InputDevice.KeyboardMouse}.
 * - Ticks Controlify sessions symmetrically for EVERY controller-bound slot (including Player 1
 *   when Player 1 uses a controller) inside that slot's isolated {@link ContextManager} scope.
 * - Polls unclaimed controllers for the Drop-In Quick Join trigger ({@code START}).
 */
public final class InputRouter {
    private static final Logger LOGGER = LoggerFactory.getLogger("TandemCraft/Input");
    private static final InputRouter INSTANCE = new InputRouter();

    private InputRouter() {}

    public static InputRouter get() {
        return INSTANCE;
    }

    /**
     * Called once per client tick to enforce managed session ownership, poll drop-in controllers,
     * and tick every controller-bound player slot (P1..P4) inside its isolated context scope.
     */
    public void tickInputs(Minecraft minecraft) {
        SplitSessionManager manager = SplitSessionManager.get();

        // 1. Always enforce the managed multiplayer invariant so world-join/respawn transitions
        //    can never leave Controlify's single-player auto-switcher running in split-screen.
        manager.syncControlifyMultiplayerState();

        // 2. Poll unclaimed Controlify controllers for Drop-In Quick Join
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

        if (!manager.isManagedInWorld()) {
            return;
        }

        // 3. Tick Controlify sessions symmetrically for ALL controller-bound slots (P1..P4)
        boolean outOfFocus = !IntegrationTestMode.isEnabled() && !minecraft.isWindowActive();
        for (PlayerSlot slot : manager.slots()) {
            if (!slot.isPrimary() && slot.connectionState() != ConnectionState.CONNECTED) {
                continue;
            }
            if (!slot.isInWorld()) {
                continue;
            }
            if (slot.inputDevice().isKeyboardMouse()) {
                manager.ensurePlainKeyboardInput(slot);
                continue;
            }
            Object controlifySession = slot.context().controlifySession();
            if (controlifySession == null) {
                continue;
            }

            try (ContextManager.Scope ignored = ContextManager.push(slot, true)) {
                ControlifyBridge.tickSession(controlifySession, outOfFocus);
            } catch (Throwable t) {
                LOGGER.error("Error ticking Controlify session for slot {}", slot.playerNumber(), t);
            }
        }
    }

    /**
     * Applies per-frame smooth camera look (right stick / gyro / touchpad) and per-frame
     * virtual mouse cursor interpolation for ALL controller-bound player slots (P1..P4)
     * when managed split-screen is active.
     */
    public void processControllerLook(float deltaTicks) {
        SplitSessionManager manager = SplitSessionManager.get();
        if (!manager.isManagedInWorld()) {
            return;
        }
        ControlifyBridge.pollFrame();
        Minecraft mc = Minecraft.getInstance();
        for (PlayerSlot slot : manager.slots()) {
            if (!slot.isPrimary() && slot.connectionState() != ConnectionState.CONNECTED) {
                continue;
            }
            if (!slot.isInWorld()) {
                continue;
            }
            Object controlifySession = slot.context().controlifySession();
            if (controlifySession == null) {
                continue;
            }

            boolean hasScreen = slot.isPrimary() ? mc.screen != null : slot.context().screen() != null;
            try (ContextManager.Scope ignored = ContextManager.push(slot, hasScreen)) {
                ControlifyBridge.processSessionLook(controlifySession, deltaTicks);
            } catch (Throwable t) {
                LOGGER.error("Error processing look/cursor input for slot {}", slot.playerNumber(), t);
            }
        }
    }

    /**
     * Returns true if global GLFW keyboard/mouse events should be delivered to the currently
     * active Minecraft context (i.e. Primary owns KeyboardMouse or split-screen is inactive).
     */
    public boolean shouldAcceptPrimaryGlfwInput() {
        SplitSessionManager manager = SplitSessionManager.get();
        if (!manager.isManagedInWorld()) {
            return true;
        }
        PlayerSlot owner = manager.keyboardMouseOwner();
        return owner == null || owner.isPrimary();
    }
}

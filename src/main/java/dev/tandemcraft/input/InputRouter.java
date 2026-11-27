package dev.tandemcraft.input;

import dev.tandemcraft.TandemConfig;
import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.session.ConnectionState;
import dev.tandemcraft.session.PlayerSlot;
import dev.tandemcraft.session.SplitSessionManager;
import dev.tandemcraft.testing.IntegrationTestMode;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Unified per-slot input router for all local split-screen players (Slots 0..3):
 * - Enforces Controlify's managed two-phase multiplayer invariant every tick.
 * - Routes GLFW Keyboard + Mouse strictly to the slot owning {@link InputDevice.KeyboardMouse}.
 * - Ticks Controlify sessions symmetrically for EVERY controller-bound slot (including Player 1
 *   when Player 1 uses a controller) inside that slot's isolated {@link ContextManager} scope.
 * - Polls unclaimed non-primary controllers for the Hold-{@code START} (1.5s) Drop-In Quick Join trigger.
 */
public final class InputRouter {
    private static final Logger LOGGER = LoggerFactory.getLogger("TandemCraft/Input");
    private static final InputRouter INSTANCE = new InputRouter();

    /** Continuous hold duration (ticks at 20 TPS) required to trigger Drop-In Quick Join (1.5s). */
    public static final int DROP_IN_HOLD_TICKS = 30;
    /** Delay (ticks) before showing the HUD progress bar so brief Start taps never flash the HUD (0.25s). */
    public static final int DROP_IN_OVERLAY_DELAY_TICKS = 5;

    public record DropInHoldProgress(
            InputDevice.ControlifyController controller,
            int targetPlayerNumber,
            float progress
    ) {}

    private @Nullable String primaryActiveControllerUid = null;
    private @Nullable InputDevice.ControlifyController dropInCandidate = null;
    private int dropInHoldTicks = 0;
    private final Set<String> dropInCooldownUntilRelease = new HashSet<>();

    private InputRouter() {}

    public static InputRouter get() {
        return INSTANCE;
    }

    /**
     * Returns active Hold-START drop-in progress for HUD rendering once held past the brief
     * tap-suppression delay, or {@code null} when no drop-in hold is in progress.
     */
    public @Nullable DropInHoldProgress activeDropInProgress() {
        if (dropInCandidate == null || dropInHoldTicks < DROP_IN_OVERLAY_DELAY_TICKS) {
            return null;
        }
        int nextPlayerNum = SplitSessionManager.get().playerCount() + 1;
        float progress = Math.min(1.0f, (float) dropInHoldTicks / (float) DROP_IN_HOLD_TICKS);
        return new DropInHoldProgress(dropInCandidate, nextPlayerNum, progress);
    }

    /**
     * Resets any in-progress drop-in hold state (e.g. on world disconnect).
     */
    public void resetDropInState() {
        this.dropInCandidate = null;
        this.dropInHoldTicks = 0;
        this.dropInCooldownUntilRelease.clear();
        this.primaryActiveControllerUid = null;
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

        // 2. Poll unclaimed non-primary Controlify controllers for Hold-START Drop-In Quick Join
        tickDropInQuickJoin(minecraft, manager);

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

    private void tickDropInQuickJoin(Minecraft minecraft, SplitSessionManager manager) {
        if (minecraft.level == null) {
            resetDropInState();
            return;
        }

        boolean dropInAllowed = TandemConfig.get().dropInWithStartEnabled()
                && manager.playerCount() < TandemConfig.get().maxPlayers();
        if (!dropInAllowed) {
            this.dropInCandidate = null;
            this.dropInHoldTicks = 0;
            this.dropInCooldownUntilRelease.clear();
            if (manager.playerCount() == 1) {
                this.primaryActiveControllerUid = ControlifyBridge.getActiveSinglePlayerController()
                        .map(InputDevice.ControlifyController::controllerUid)
                        .orElse(null);
            } else {
                this.primaryActiveControllerUid = null;
            }
            return;
        }

        List<InputDevice.ControlifyController> holdingStart = ControlifyBridge.getUnclaimedControllersHoldingDropIn();

        // Release cooldown once the user lets go of START on that controller
        if (!this.dropInCooldownUntilRelease.isEmpty()) {
            Set<String> currentlyHeldUids = new HashSet<>(holdingStart.size());
            for (InputDevice.ControlifyController c : holdingStart) {
                currentlyHeldUids.add(c.controllerUid());
            }
            this.dropInCooldownUntilRelease.retainAll(currentlyHeldUids);
        }

        // Exclude Player 1's active single-player controller (so pressing/holding START to pause
        // while playing solo on a controller can NEVER accidentally spawn Player 2) and any
        // controller still in post-join release cooldown.
        String protectedPrimaryUid = manager.playerCount() == 1 ? this.primaryActiveControllerUid : null;
        InputDevice.ControlifyController nextCandidate = null;

        if (this.dropInCandidate != null) {
            String prevUid = this.dropInCandidate.controllerUid();
            if (!prevUid.equals(protectedPrimaryUid) && !this.dropInCooldownUntilRelease.contains(prevUid)) {
                for (InputDevice.ControlifyController c : holdingStart) {
                    if (c.controllerUid().equals(prevUid)) {
                        nextCandidate = c;
                        break;
                    }
                }
            }
        }

        if (nextCandidate == null) {
            for (InputDevice.ControlifyController c : holdingStart) {
                String uid = c.controllerUid();
                if (!uid.equals(protectedPrimaryUid) && !this.dropInCooldownUntilRelease.contains(uid)) {
                    nextCandidate = c;
                    break;
                }
            }
        }

        if (nextCandidate != null) {
            if (this.dropInCandidate != null && this.dropInCandidate.controllerUid().equals(nextCandidate.controllerUid())) {
                this.dropInHoldTicks++;
            } else {
                this.dropInCandidate = nextCandidate;
                this.dropInHoldTicks = 1;
            }

            if (this.dropInHoldTicks >= DROP_IN_HOLD_TICKS) {
                InputDevice.ControlifyController joining = this.dropInCandidate;
                this.dropInCooldownUntilRelease.add(joining.controllerUid());
                this.dropInCandidate = null;
                this.dropInHoldTicks = 0;

                // If Player 1 was actively playing solo with a DIFFERENT controller before P2 held START,
                // preserve Player 1's controller on Slot 0 instead of snapping Slot 0 back to KB+M.
                if (manager.playerCount() == 1
                        && manager.primarySlot().inputDevice().isKeyboardMouse()
                        && protectedPrimaryUid != null
                        && !protectedPrimaryUid.equals(joining.controllerUid())) {
                    for (InputDevice.ControlifyController connected : ControlifyBridge.getConnectedControllers()) {
                        if (connected.controllerUid().equals(protectedPrimaryUid)) {
                            manager.bindInputDevice(manager.primarySlot(), connected);
                            break;
                        }
                    }
                }

                this.primaryActiveControllerUid = null;
                LOGGER.info("Hold-START drop-in completed on controller '{}' — adding secondary player!", joining.displayName());
                manager.addSecondaryPlayer(null, joining);
            }
        } else {
            this.dropInCandidate = null;
            this.dropInHoldTicks = 0;

            // Only refresh P1's active controller tracking when no controller is currently holding START,
            // so a second player holding START cannot hijack primaryActiveControllerUid on tick 1.
            if (manager.playerCount() == 1) {
                this.primaryActiveControllerUid = ControlifyBridge.getActiveSinglePlayerController()
                        .map(InputDevice.ControlifyController::controllerUid)
                        .orElse(null);
            } else {
                this.primaryActiveControllerUid = null;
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

package dev.tandemcraft.session;

import dev.tandemcraft.TandemConfig;
import dev.tandemcraft.input.ControlifyBridge;
import dev.tandemcraft.input.InputDevice;
import dev.tandemcraft.network.AccountSession;
import dev.tandemcraft.network.OfflineAccountProvider;
import dev.tandemcraft.network.SessionConnector;
import dev.tandemcraft.network.WorldConnectionTarget;
import dev.tandemcraft.ui.SplitScreenToast;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Central coordinator for all active local split-screen player slots (Slot 0..3).
 * Supports adding/removing players both before world join and live mid-world (hot-join).
 */
public final class SplitSessionManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("TandemCraft/Session");
    private static final SplitSessionManager INSTANCE = new SplitSessionManager();

    private final List<PlayerSlot> slots = new ArrayList<>();
    private final List<PlayerSlot> pendingRemovals = new ArrayList<>();
    private @Nullable WorldConnectionTarget activeTarget;
    private boolean initializedPrimary = false;

    private SplitSessionManager() {}

    public static SplitSessionManager get() {
        return INSTANCE;
    }

    public void ensurePrimarySlot() {
        if (initializedPrimary && !slots.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        String primaryName = mc != null && mc.getUser() != null ? mc.getUser().getName() : "Player1";
        AccountSession primarySession = OfflineAccountProvider.INSTANCE.createSession(primaryName);
        PlayerSlot primary = new PlayerSlot(0, primarySession, InputDevice.KeyboardMouse.INSTANCE, ConnectionState.PRIMARY);
        slots.clear();
        slots.add(primary);
        initializedPrimary = true;
    }

    public List<PlayerSlot> slots() {
        ensurePrimarySlot();
        return Collections.unmodifiableList(slots);
    }

    public PlayerSlot primarySlot() {
        ensurePrimarySlot();
        return slots.get(0);
    }

    public List<PlayerSlot> secondarySlots() {
        ensurePrimarySlot();
        if (slots.size() <= 1) return List.of();
        return List.copyOf(slots.subList(1, slots.size()));
    }

    public int playerCount() {
        ensurePrimarySlot();
        return slots.size();
    }

    /**
     * True as soon as 2+ player slots exist and a world is loaded or loading ({@code mc.level != null}),
     * even before {@code mc.player} finishes constructing during login/respawn transitions.
     * Drives Controlify's managed two-phase multiplayer mode without login-order races.
     */
    public boolean isManagedInWorld() {
        ensurePrimarySlot();
        if (slots.size() <= 1) return false;
        Minecraft mc = Minecraft.getInstance();
        return mc != null && mc.level != null;
    }

    /**
     * True when at least one secondary player slot exists and split-screen rendering should engage.
     */
    public boolean isSplitScreenActive() {
        ensurePrimarySlot();
        if (slots.size() <= 1) return false;
        Minecraft mc = Minecraft.getInstance();
        return mc != null && mc.level != null && mc.player != null;
    }

    /**
     * Returns all slots that should be rendered into viewports on the current frame.
     */
    public List<PlayerSlot> renderableSlots() {
        ensurePrimarySlot();
        List<PlayerSlot> active = new ArrayList<>(slots.size());
        active.add(slots.get(0));
        for (int i = 1; i < slots.size(); i++) {
            PlayerSlot slot = slots.get(i);
            if (slot.connectionState() == ConnectionState.CONNECTED || slot.connectionState() == ConnectionState.CONNECTING) {
                active.add(slot);
            }
        }
        return active;
    }

    /**
     * Adds a new secondary player (Slots 1..3), optionally binding a specific controller
     * and hot-joining immediately if Player 1 is already in a world.
     */
    public Optional<PlayerSlot> addSecondaryPlayer(@Nullable String preferredName, @Nullable InputDevice preferredDevice) {
        ensurePrimarySlot();
        if (slots.size() >= TandemConfig.get().maxPlayers()) {
            return Optional.empty();
        }

        int newIndex = allocateUnusedSlotIndex();
        if (newIndex < 0) {
            return Optional.empty();
        }
        String name = (preferredName != null && !preferredName.isBlank())
                ? preferredName
                : allocateDefaultPlayerName(newIndex);
        AccountSession account = OfflineAccountProvider.INSTANCE.createSession(name);

        InputDevice device = preferredDevice;
        if (device == null) {
            List<InputDevice.ControlifyController> unclaimed = ControlifyBridge.getUnclaimedControllers();
            device = unclaimed.isEmpty() ? InputDevice.Unassigned.INSTANCE : unclaimed.get(0);
        }

        PlayerSlot slot = new PlayerSlot(newIndex, account, device, ConnectionState.READY);
        slots.add(slot);
        bindInputDevice(slot, device);
        syncControlifyMultiplayerState();

        recomputeLayout();

        // Hot-join immediately if Primary is already in a singleplayer or multiplayer world!
        if (activeTarget != null && Minecraft.getInstance().level != null) {
            SessionConnector.get().connectSecondarySlot(slot, activeTarget);
        }

        SplitScreenToast.showPlayerJoined(slot);
        LOGGER.info("Added split-screen player slot {} ({}) with input {}", slot.playerNumber(), slot.displayName(), device.displayName());
        return Optional.of(slot);
    }

    private int allocateUnusedSlotIndex() {
        int max = TandemConfig.get().maxPlayers();
        for (int candidate = 1; candidate < max; candidate++) {
            boolean used = false;
            for (PlayerSlot existing : slots) {
                if (existing.slotIndex() == candidate) {
                    used = true;
                    break;
                }
            }
            if (!used) {
                return candidate;
            }
        }
        return -1;
    }

    private String allocateDefaultPlayerName(int slotIndex) {
        String base = "Player" + (slotIndex + 1);
        if (!isNameInUse(base)) {
            return base;
        }
        for (int n = 2; n <= 16; n++) {
            String candidate = "Player" + n;
            if (!isNameInUse(candidate)) {
                return candidate;
            }
        }
        return base + "_" + System.nanoTime() % 1000;
    }

    private boolean isNameInUse(String name) {
        for (PlayerSlot existing : slots) {
            if (existing.displayName().equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    public boolean removeSecondaryPlayer(int slotIndex) {
        ensurePrimarySlot();
        if (slotIndex <= 0 || slotIndex >= slots.size()) {
            return false;
        }
        PlayerSlot removed = slots.remove(slotIndex);
        ControlifyBridge.releaseAllForSlot(removed.slotId());
        removed.context().dispose(removed);
        SplitScreenToast.showPlayerLeft(removed);

        syncControlifyMultiplayerState();
        recomputeLayout();
        LOGGER.info("Removed split-screen player {} ({})", removed.playerNumber(), removed.displayName());
        return true;
    }

    /**
     * Schedules a secondary player slot for safe removal outside any active {@link dev.tandemcraft.context.ContextManager} scope.
     * Used when a secondary player triggers {@code Minecraft.disconnect()} (e.g. clicking "Save and Quit" in PauseScreen).
     */
    public void requestRemoveSlot(@Nullable PlayerSlot slot) {
        if (slot == null || slot.isPrimary()) {
            return;
        }
        if (!pendingRemovals.contains(slot)) {
            pendingRemovals.add(slot);
        }
    }

    /**
     * Executes any deferred secondary player removals safely between context scopes.
     */
    public void processPendingRemovals() {
        if (pendingRemovals.isEmpty()) {
            return;
        }
        List<PlayerSlot> toRemove = List.copyOf(pendingRemovals);
        pendingRemovals.clear();
        for (PlayerSlot slot : toRemove) {
            int idx = slots.indexOf(slot);
            if (idx > 0) {
                removeSecondaryPlayer(idx);
            }
        }
    }

    public void bindInputDevice(PlayerSlot slot, InputDevice device) {
        ControlifyBridge.releaseAllForSlot(slot.slotId());

        // KeyboardMouse can only be bound to one slot at a time in Milestone 1
        if (device instanceof InputDevice.KeyboardMouse) {
            for (PlayerSlot other : slots) {
                if (other != slot && other.inputDevice() instanceof InputDevice.KeyboardMouse) {
                    other.setInputDevice(InputDevice.Unassigned.INSTANCE);
                }
            }
            slot.setInputDevice(device);
            slot.context().setControlifySession(null);
            ensurePlainKeyboardInput(slot);
            syncControlifyMultiplayerState();
            return;
        }

        if (device instanceof InputDevice.ControlifyController controller) {
            // Release from any other slot first
            for (PlayerSlot other : slots) {
                if (other != slot && other.inputDevice() instanceof InputDevice.ControlifyController otherCtrl
                        && otherCtrl.controllerUid().equals(controller.controllerUid())) {
                    other.setInputDevice(InputDevice.Unassigned.INSTANCE);
                    other.context().setControlifySession(null);
                    ControlifyBridge.releaseController(controller.controllerUid());
                }
            }
            ControlifyBridge.claimController(controller.controllerUid(), slot.slotId());
            slot.setInputDevice(controller);
            // Every controller-bound slot in split-screen uses strict controller-only input
            // (allowKeyboardFallback = false) so KB+M never bleeds into controller slots.
            Object session = ControlifyBridge.createSession(slot.slotId(), controller.controllerUid(), false);
            slot.context().setControlifySession(session);
            syncControlifyMultiplayerState();
            return;
        }

        slot.setInputDevice(InputDevice.Unassigned.INSTANCE);
        slot.context().setControlifySession(null);
        ensurePlainKeyboardInput(slot);
        syncControlifyMultiplayerState();
    }

    /**
     * Synchronizes Controlify's managed two-phase multiplayer mode with whether split-screen is
     * active in a loaded/loading world.
     * On the Title Screen / main menus ({@code mc.level == null}), managed mode stays off so any
     * controller can navigate menus freely even after being pre-assigned to P2/P3.
     * The instant a world starts loading with 2+ slots, managed mode engages so Controlify's
     * global single-player auto-switcher stops and all slots route strictly through explicit sessions.
     */
    public void syncControlifyMultiplayerState() {
        ensurePrimarySlot();
        boolean managedInWorld = isManagedInWorld();
        boolean primaryKbOnly = managedInWorld && primarySlot().inputDevice().isKeyboardMouse();
        ControlifyBridge.setPrimaryUsesKeyboardMouse(primaryKbOnly);
        ControlifyBridge.setMultiplayerMode(managedInWorld);

        if (managedInWorld) {
            for (PlayerSlot slot : slots) {
                if (slot.inputDevice().isKeyboardMouse()) {
                    ensurePlainKeyboardInput(slot);
                }
            }
        }
    }

    /**
     * Ensures a Keyboard+Mouse (or unassigned) slot uses plain {@link net.minecraft.client.player.KeyboardInput}
     * and never a stale {@code DualInput} or {@code ControllerPlayerMovement} left over from menus or rebinding.
     */
    public void ensurePlainKeyboardInput(PlayerSlot slot) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null) return;
        net.minecraft.client.player.LocalPlayer player = slot.isPrimary() ? mc.player : slot.context().player();
        if (player != null && player.input != null && player.input.getClass() != net.minecraft.client.player.KeyboardInput.class) {
            player.input = new net.minecraft.client.player.KeyboardInput(mc.options);
        }
    }

    public @Nullable PlayerSlot keyboardMouseOwner() {
        ensurePrimarySlot();
        for (PlayerSlot slot : slots) {
            if (slot.inputDevice().isKeyboardMouse()) {
                return slot;
            }
        }
        return null;
    }

    public void onPrimaryWorldJoined(WorldConnectionTarget target) {
        ensurePrimarySlot();
        this.activeTarget = target;
        recomputeLayout();
        syncControlifyMultiplayerState();

        for (PlayerSlot secondary : secondarySlots()) {
            if (secondary.connectionState() == ConnectionState.READY || secondary.connectionState() == ConnectionState.DISCONNECTED) {
                SessionConnector.get().connectSecondarySlot(secondary, target);
            }
        }
    }

    public void onPrimaryWorldLeft() {
        this.activeTarget = null;
        for (PlayerSlot secondary : secondarySlots()) {
            secondary.context().dispose(secondary);
            secondary.setConnectionState(ConnectionState.READY);
        }
        syncControlifyMultiplayerState();
        recomputeLayout();
        dev.tandemcraft.render.SplitRenderOrchestrator.get().restorePrimaryFullViewport(Minecraft.getInstance());
    }

    public @Nullable WorldConnectionTarget activeTarget() {
        return activeTarget;
    }

    public void setActiveTarget(@Nullable WorldConnectionTarget activeTarget) {
        this.activeTarget = activeTarget;
    }

    public void recomputeLayout() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) return;
        recomputeLayout(mc.getWindow().getWidth(), mc.getWindow().getHeight());
    }

    public void recomputeLayout(int framebufferWidth, int framebufferHeight) {
        ensurePrimarySlot();
        List<PlayerSlot> active = isSplitScreenActive() ? renderableSlots() : List.of(primarySlot());
        List<ViewportRect> rects = TandemConfig.get().layoutMode().computeViewports(
                active.size(),
                framebufferWidth,
                framebufferHeight,
                TandemConfig.get().dividerWidthPx()
        );
        for (int i = 0; i < active.size() && i < rects.size(); i++) {
            active.get(i).setViewportRect(rects.get(i));
        }
    }

    /**
     * Smart Pause: in singleplayer with 2+ local players, only pause the IntegratedServer
     * if Smart Pause is disabled OR every active local player has a PauseScreen open.
     */
    public boolean shouldPauseIntegratedServer(boolean primaryWantsPause) {
        if (!isSplitScreenActive()) {
            return primaryWantsPause;
        }
        if (!TandemConfig.get().smartPauseEnabled()) {
            return primaryWantsPause;
        }
        if (!primaryWantsPause) {
            return false;
        }
        for (PlayerSlot secondary : secondarySlots()) {
            if (secondary.connectionState() == ConnectionState.CONNECTED
                    && !(secondary.context().screen() instanceof PauseScreen)) {
                return false;
            }
        }
        return true;
    }
}

package dev.tandemcraft.session;

import dev.tandemcraft.input.InputDevice;
import dev.tandemcraft.network.AccountSession;
import dev.tandemcraft.network.OfflineAccountProvider;

import java.util.Objects;

/**
 * Represents one local split-screen player seat (Slot 0 = primary, Slots 1..3 = secondary).
 */
public final class PlayerSlot {
    private final int slotIndex;
    private final String slotId;
    private AccountSession accountSession;
    private InputDevice inputDevice;
    private ConnectionState connectionState;
    private ViewportRect viewportRect = ViewportRect.EMPTY;
    private int guiScaleOverride = 0; // 0 = auto
    private final PlayerContext context = new PlayerContext();

    public PlayerSlot(
            int slotIndex,
            AccountSession accountSession,
            InputDevice inputDevice,
            ConnectionState initialState
    ) {
        this.slotIndex = slotIndex;
        this.slotId = "slot-" + slotIndex;
        this.accountSession = Objects.requireNonNull(accountSession, "accountSession");
        this.inputDevice = Objects.requireNonNull(inputDevice, "inputDevice");
        this.connectionState = Objects.requireNonNull(initialState, "initialState");
    }

    public int slotIndex() {
        return slotIndex;
    }

    public int playerNumber() {
        return slotIndex + 1;
    }

    public String slotId() {
        return slotId;
    }

    public boolean isPrimary() {
        return slotIndex == 0;
    }

    public AccountSession accountSession() {
        return accountSession;
    }

    public void setUsername(String username) {
        this.accountSession = OfflineAccountProvider.INSTANCE.createSession(username);
    }

    public void setAccountSession(AccountSession accountSession) {
        this.accountSession = Objects.requireNonNull(accountSession, "accountSession");
    }

    public String displayName() {
        return accountSession.username();
    }

    public InputDevice inputDevice() {
        return inputDevice;
    }

    public void setInputDevice(InputDevice inputDevice) {
        this.inputDevice = Objects.requireNonNull(inputDevice, "inputDevice");
    }

    public ConnectionState connectionState() {
        return connectionState;
    }

    public void setConnectionState(ConnectionState connectionState) {
        this.connectionState = Objects.requireNonNull(connectionState, "connectionState");
    }

    public ViewportRect viewportRect() {
        return viewportRect;
    }

    public void setViewportRect(ViewportRect viewportRect) {
        this.viewportRect = viewportRect != null ? viewportRect : ViewportRect.EMPTY;
    }

    public int guiScaleOverride() {
        return guiScaleOverride;
    }

    public void setGuiScaleOverride(int guiScaleOverride) {
        this.guiScaleOverride = Math.max(0, Math.min(6, guiScaleOverride));
    }

    public PlayerContext context() {
        return context;
    }

    public boolean isInWorld() {
        if (isPrimary()) {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            return mc != null && mc.player != null && mc.level != null;
        }
        return context.player() != null && context.level() != null;
    }
}

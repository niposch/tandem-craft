package dev.tandemcraft.ui;

import dev.tandemcraft.session.PlayerSlot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;

/**
 * Non-intrusive toast notifications for drop-in joins and player leaves.
 */
public final class SplitScreenToast {
    private static final SystemToast.SystemToastId TOAST_ID = new SystemToast.SystemToastId(4000L);

    private SplitScreenToast() {}

    public static void showPlayerJoined(PlayerSlot slot) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getToasts() == null) return;
        SystemToast.addOrUpdate(
                mc.getToasts(),
                TOAST_ID,
                Component.translatable("tandemcraft.toast.dropin.title", slot.playerNumber()),
                Component.translatable("tandemcraft.toast.dropin.description", slot.displayName(), slot.inputDevice().displayName())
        );
    }

    public static void showPlayerLeft(PlayerSlot slot) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getToasts() == null) return;
        SystemToast.addOrUpdate(
                mc.getToasts(),
                TOAST_ID,
                Component.translatable("tandemcraft.toast.left.title", slot.playerNumber()),
                Component.translatable("tandemcraft.toast.left.description", slot.displayName())
        );
    }
}

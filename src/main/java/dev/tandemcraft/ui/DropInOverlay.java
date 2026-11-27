package dev.tandemcraft.ui;

import dev.tandemcraft.input.InputRouter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * Renders a sleek centered progress pill whenever an unclaimed non-primary controller
 * is holding START to drop in as a new split-screen player.
 */
public final class DropInOverlay {
    private DropInOverlay() {}

    public static void render(GuiGraphics graphics) {
        InputRouter.DropInHoldProgress state = InputRouter.get().activeDropInProgress();
        if (state == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.font == null) {
            return;
        }

        Component label = Component.translatable(
                "tandemcraft.hud.dropin_holding",
                state.controller().displayName(),
                state.targetPlayerNumber()
        );

        int guiW = graphics.guiWidth();
        int guiH = graphics.guiHeight();
        int textW = mc.font.width(label);
        int padX = 10;
        int boxW = Math.max(170, Math.min(guiW - 16, textW + padX * 2));
        int boxH = 28;
        int x = (guiW - boxW) / 2;
        int y = Math.max(12, guiH - 68);

        // Dark translucent pill background + subtle 1px border
        graphics.fill(x, y, x + boxW, y + boxH, 0xCC0F141D);
        graphics.fill(x, y, x + boxW, y + 1, 0xFF3A4C66);
        graphics.fill(x, y + boxH - 1, x + boxW, y + boxH, 0xFF3A4C66);
        graphics.fill(x, y, x + 1, y + boxH, 0xFF3A4C66);
        graphics.fill(x + boxW - 1, y, x + boxW, y + boxH, 0xFF3A4C66);

        // Label
        graphics.drawCenteredString(mc.font, label, guiW / 2, y + 5, 0xFFF0F5FF);

        // Progress bar track + fill
        int barMargin = 8;
        int barX = x + barMargin;
        int barY = y + boxH - 9;
        int barW = boxW - barMargin * 2;
        int barH = 4;
        graphics.fill(barX, barY, barX + barW, barY + barH, 0xFF1F2A3A);

        float clamped = Mth.clamp(state.progress(), 0.0f, 1.0f);
        int fillW = Math.round(barW * clamped);
        if (fillW > 0) {
            graphics.fill(barX, barY, barX + fillW, barY + barH, 0xFF4CA8FF);
        }
    }
}

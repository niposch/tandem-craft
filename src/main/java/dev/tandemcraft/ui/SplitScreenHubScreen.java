package dev.tandemcraft.ui;

import dev.tandemcraft.TandemConfig;
import dev.tandemcraft.input.ControlifyBridge;
import dev.tandemcraft.input.InputDevice;
import dev.tandemcraft.render.backend.RendererRegistry;
import dev.tandemcraft.session.PlayerSlot;
import dev.tandemcraft.session.SplitSessionManager;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Split-Screen Hub UX screen accessible from the Title Screen, Pause Menu, or hotkey (F8).
 * Supports adding/removing players both before entering a world and live mid-world (hot-join),
 * renaming offline profiles, assigning KB+M or Controlify controllers, switching layouts,
 * and toggling Smart Pause.
 */
public final class SplitScreenHubScreen extends Screen {
    private final @Nullable Screen parent;

    public SplitScreenHubScreen(@Nullable Screen parent) {
        super(Component.translatable("tandemcraft.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        clearWidgets();

        SplitSessionManager manager = SplitSessionManager.get();
        TandemConfig config = TandemConfig.get();

        int centerX = this.width / 2;
        int topControlsY = 34;

        // Top toolbar: Layout cycle, Smart Pause toggle, + Add Player
        addRenderableWidget(Button.builder(
                        Component.translatable("tandemcraft.button.layout", Component.translatable(config.layoutMode().translationKey())),
                        btn -> {
                            config.cycleLayoutMode();
                            manager.recomputeLayout();
                            rebuildWidgets();
                        })
                .bounds(centerX - 185, topControlsY, 120, 20)
                .build());

        addRenderableWidget(Button.builder(
                        Component.translatable("tandemcraft.button.smart_pause", config.smartPauseEnabled() ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF),
                        btn -> {
                            config.setSmartPauseEnabled(!config.smartPauseEnabled());
                            rebuildWidgets();
                        })
                .bounds(centerX - 60, topControlsY, 120, 20)
                .build());

        Button addBtn = Button.builder(
                        Component.translatable("tandemcraft.button.add_player"),
                        btn -> {
                            manager.addSecondaryPlayer(null, null);
                            rebuildWidgets();
                        })
                .bounds(centerX + 65, topControlsY, 120, 20)
                .build();
        addBtn.active = manager.playerCount() < config.maxPlayers();
        addRenderableWidget(addBtn);

        // Player Slot Cards (Slot 1..4)
        List<PlayerSlot> slots = manager.slots();
        int cardStartY = 66;
        int cardHeight = 36;
        int cardWidth = 370;
        int cardLeft = centerX - cardWidth / 2;

        for (int i = 0; i < slots.size(); i++) {
            PlayerSlot slot = slots.get(i);
            int rowY = cardStartY + i * (cardHeight + 6);

            // Username EditBox (editable for secondary offline slots)
            EditBox nameBox = new EditBox(this.font, cardLeft + 34, rowY + 8, 105, 18, Component.literal("Player " + slot.playerNumber()));
            nameBox.setMaxLength(16);
            nameBox.setValue(slot.displayName());
            nameBox.setEditable(!slot.isPrimary());
            if (!slot.isPrimary()) {
                nameBox.setResponder(slot::setUsername);
            }
            addRenderableWidget(nameBox);

            // Input Device Cycle Button
            Button deviceBtn = Button.builder(
                            Component.translatable("tandemcraft.button.input_device", slot.inputDevice().displayName()),
                            btn -> {
                                cycleInputDevice(manager, slot);
                                rebuildWidgets();
                            })
                    .bounds(cardLeft + 145, rowY + 7, 155, 20)
                    .build();
            addRenderableWidget(deviceBtn);

            // Remove Button for secondary slots
            if (!slot.isPrimary()) {
                int removeIdx = i;
                addRenderableWidget(Button.builder(
                                Component.translatable("tandemcraft.button.remove_player"),
                                btn -> {
                                    manager.removeSecondaryPlayer(removeIdx);
                                    rebuildWidgets();
                                })
                        .bounds(cardLeft + 306, rowY + 7, 58, 20)
                        .build());
            }
        }

        // Done Button
        addRenderableWidget(Button.builder(
                        Component.translatable("tandemcraft.button.done"),
                        btn -> onClose())
                .bounds(centerX - 100, this.height - 28, 200, 20)
                .build());
    }

    private void cycleInputDevice(SplitSessionManager manager, PlayerSlot slot) {
        List<InputDevice> options = new ArrayList<>();
        options.add(InputDevice.KeyboardMouse.INSTANCE);
        options.addAll(ControlifyBridge.getConnectedControllers());
        options.add(InputDevice.Unassigned.INSTANCE);

        int currentIdx = -1;
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).id().equals(slot.inputDevice().id())) {
                currentIdx = i;
                break;
            }
        }
        InputDevice next = options.get((currentIdx + 1) % options.size());
        manager.bindInputDevice(slot, next);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);

        int centerX = this.width / 2;
        graphics.drawCenteredString(this.font, this.title, centerX, 10, 0xFFFFFFFF);

        String rendererLabel = Component.translatable(
                "tandemcraft.renderer.active",
                RendererRegistry.get().activeBackend().displayName()
        ).getString();
        graphics.drawCenteredString(this.font, rendererLabel, centerX, 22, 0xFF8FB3D9);

        List<PlayerSlot> slots = SplitSessionManager.get().slots();
        int cardStartY = 66;
        int cardHeight = 36;
        int cardWidth = 370;
        int cardLeft = centerX - cardWidth / 2;

        for (int i = 0; i < slots.size(); i++) {
            PlayerSlot slot = slots.get(i);
            int rowY = cardStartY + i * (cardHeight + 6);

            // Card backdrop
            graphics.fill(cardLeft, rowY, cardLeft + cardWidth, rowY + cardHeight, 0xAA161B24);
            graphics.renderOutline(cardLeft, rowY, cardWidth, cardHeight, slot.isPrimary() ? 0xFF3E6C9A : 0xFF2E3A4D);

            // Slot number badge
            graphics.drawString(this.font, "P" + slot.playerNumber(), cardLeft + 10, rowY + 13, 0xFFE6EDF7, true);

            // Status text under/right of card
            Component status = Component.translatable(slot.connectionState().translationKey());
            int statusColor = switch (slot.connectionState()) {
                case PRIMARY, CONNECTED -> 0xFF6EE7B7;
                case CONNECTING -> 0xFFFDE047;
                case READY -> 0xFF93C5FD;
                case DISCONNECTED -> 0xFFF87171;
            };
            if (slot.isPrimary()) {
                graphics.drawString(this.font, status, cardLeft + 308, rowY + 13, statusColor, false);
            } else {
                graphics.drawString(this.font, status, cardLeft + 34, rowY + 27, statusColor, false);
            }
        }
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }
}

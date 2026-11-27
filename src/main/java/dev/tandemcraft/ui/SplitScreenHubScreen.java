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
 * Responsive to both full-screen and compact 2x2 split-screen quadrants, and automatically
 * refreshes when controllers are hot-plugged or unplugged.
 */
public final class SplitScreenHubScreen extends Screen {
    private final @Nullable Screen parent;
    private int lastKnownControllerCount = -1;

    public SplitScreenHubScreen(@Nullable Screen parent) {
        super(Component.translatable("tandemcraft.title"));
        this.parent = parent;
    }

    private int computeCardWidth() {
        return Math.max(220, Math.min(370, this.width - 12));
    }

    private int computeCardHeight() {
        return this.height < 230 ? 28 : 36;
    }

    private int computeCardStartY() {
        return this.height < 230 ? 52 : 66;
    }

    @Override
    protected void init() {
        clearWidgets();

        SplitSessionManager manager = SplitSessionManager.get();
        TandemConfig config = TandemConfig.get();
        this.lastKnownControllerCount = ControlifyBridge.getConnectedControllers().size();

        int centerX = this.width / 2;
        int cardWidth = computeCardWidth();
        int cardLeft = centerX - cardWidth / 2;
        int topControlsY = this.height < 230 ? 28 : 34;
        int gap = 4;
        int topBtnW = (cardWidth - gap * 2) / 3;

        // Top toolbar: Layout cycle, Smart Pause toggle, + Add Player
        addRenderableWidget(Button.builder(
                        Component.translatable("tandemcraft.button.layout", Component.translatable(config.layoutMode().translationKey())),
                        btn -> {
                            config.cycleLayoutMode();
                            manager.recomputeLayout();
                            rebuildWidgets();
                        })
                .bounds(cardLeft, topControlsY, topBtnW, 20)
                .build());

        addRenderableWidget(Button.builder(
                        Component.translatable("tandemcraft.button.smart_pause", config.smartPauseEnabled() ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF),
                        btn -> {
                            config.setSmartPauseEnabled(!config.smartPauseEnabled());
                            rebuildWidgets();
                        })
                .bounds(cardLeft + topBtnW + gap, topControlsY, topBtnW, 20)
                .build());

        Button addBtn = Button.builder(
                        Component.translatable("tandemcraft.button.add_player"),
                        btn -> {
                            manager.addSecondaryPlayer(null, null);
                            rebuildWidgets();
                        })
                .bounds(cardLeft + (topBtnW + gap) * 2, topControlsY, cardWidth - (topBtnW + gap) * 2, 20)
                .build();
        addBtn.active = manager.playerCount() < config.maxPlayers();
        addRenderableWidget(addBtn);

        // Player Slot Cards (Slot 1..4)
        List<PlayerSlot> slots = manager.slots();
        int cardStartY = computeCardStartY();
        int cardHeight = computeCardHeight();
        int rowGap = this.height < 230 ? 3 : 6;

        int nameW = Math.max(66, (int) (cardWidth * 0.27));
        int removeW = Math.max(46, (int) (cardWidth * 0.16));
        int deviceX = cardLeft + 26 + nameW + 4;
        int deviceW = Math.max(80, cardWidth - (26 + nameW + 4) - removeW - 8);

        for (int i = 0; i < slots.size(); i++) {
            PlayerSlot slot = slots.get(i);
            int rowY = cardStartY + i * (cardHeight + rowGap);
            int widgetY = rowY + Math.max(4, (cardHeight - 20) / 2);

            EditBox nameBox = new EditBox(this.font, cardLeft + 26, widgetY + 1, nameW, 18, Component.literal("Player " + slot.playerNumber()));
            nameBox.setMaxLength(16);
            nameBox.setValue(slot.displayName());
            nameBox.setEditable(!slot.isPrimary());
            if (!slot.isPrimary()) {
                nameBox.setResponder(slot::setUsername);
            }
            addRenderableWidget(nameBox);

            Button deviceBtn = Button.builder(
                            Component.translatable("tandemcraft.button.input_device", slot.inputDevice().displayName()),
                            btn -> {
                                cycleInputDevice(manager, slot);
                                rebuildWidgets();
                            })
                    .bounds(deviceX, widgetY, deviceW, 20)
                    .build();
            addRenderableWidget(deviceBtn);

            if (!slot.isPrimary()) {
                int removeIdx = i;
                addRenderableWidget(Button.builder(
                                Component.translatable("tandemcraft.button.remove_player"),
                                btn -> {
                                    manager.removeSecondaryPlayer(removeIdx);
                                    rebuildWidgets();
                                })
                        .bounds(cardLeft + cardWidth - removeW - 4, widgetY, removeW, 20)
                        .build());
            }
        }

        // Bottom bar: Drop-In toggle + Done button
        int bottomY = this.height - 24;
        int dropInW = (cardWidth - gap) / 2;
        int doneW = cardWidth - dropInW - gap;
        addRenderableWidget(Button.builder(
                        Component.translatable(config.dropInWithStartEnabled()
                                ? "tandemcraft.button.dropin_hold"
                                : "tandemcraft.button.dropin_off"),
                        btn -> {
                            config.setDropInWithStartEnabled(!config.dropInWithStartEnabled());
                            rebuildWidgets();
                        })
                .bounds(cardLeft, bottomY, dropInW, 20)
                .build());
        addRenderableWidget(Button.builder(
                        Component.translatable("tandemcraft.button.done"),
                        btn -> onClose())
                .bounds(cardLeft + dropInW + gap, bottomY, doneW, 20)
                .build());
    }

    @Override
    public void tick() {
        super.tick();
        int currentControllers = ControlifyBridge.getConnectedControllers().size();
        if (currentControllers != this.lastKnownControllerCount) {
            this.lastKnownControllerCount = currentControllers;
            rebuildWidgets();
        }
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
        graphics.drawCenteredString(this.font, this.title, centerX, 6, 0xFFFFFFFF);

        int ctrlCount = ControlifyBridge.getConnectedControllers().size();
        String subtitle = Component.translatable(
                "tandemcraft.renderer.active",
                RendererRegistry.get().activeBackend().displayName()
        ).getString() + "  |  Controllers: " + ctrlCount;
        graphics.drawCenteredString(this.font, subtitle, centerX, 17, 0xFF8FB3D9);

        List<PlayerSlot> slots = SplitSessionManager.get().slots();
        int cardWidth = computeCardWidth();
        int cardLeft = centerX - cardWidth / 2;
        int cardStartY = computeCardStartY();
        int cardHeight = computeCardHeight();
        int rowGap = this.height < 230 ? 3 : 6;

        for (int i = 0; i < slots.size(); i++) {
            PlayerSlot slot = slots.get(i);
            int rowY = cardStartY + i * (cardHeight + rowGap);

            graphics.fill(cardLeft, rowY, cardLeft + cardWidth, rowY + cardHeight, 0xAA161B24);
            graphics.renderOutline(cardLeft, rowY, cardWidth, cardHeight, slot.isPrimary() ? 0xFF3E6C9A : 0xFF2E3A4D);

            int textY = rowY + Math.max(6, (cardHeight - 8) / 2);
            graphics.drawString(this.font, "P" + slot.playerNumber(), cardLeft + 6, textY, 0xFFE6EDF7, true);

            if (slot.isPrimary()) {
                Component status = Component.translatable(slot.connectionState().translationKey());
                int removeW = Math.max(46, (int) (cardWidth * 0.16));
                graphics.drawString(this.font, status, cardLeft + cardWidth - removeW - 2, textY, 0xFF6EE7B7, false);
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

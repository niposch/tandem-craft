package dev.tandemcraft.mixin.core;

import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.session.SplitSessionManager;
import dev.tandemcraft.ui.SplitScreenHubScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PauseScreen.class)
public abstract class PauseScreenMixin extends Screen {
    protected PauseScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void tandem$addPauseSplitScreenButton(CallbackInfo ci) {
        if (ContextManager.isInSecondaryContext()) {
            return;
        }
        int count = SplitSessionManager.get().playerCount();
        Component label = count > 1
                ? Component.translatable("tandemcraft.button.splitscreen_active", count)
                : Component.translatable("tandemcraft.button.splitscreen");

        this.addRenderableWidget(Button.builder(label, btn -> {
                    if (this.minecraft != null) {
                        this.minecraft.setScreen(new SplitScreenHubScreen(this));
                    }
                })
                .bounds(this.width / 2 - 102, this.height / 4 + 144, 204, 20)
                .build());
    }
}

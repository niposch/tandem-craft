package dev.tandemcraft.mixin.core;

import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.network.SessionConnector;
import dev.tandemcraft.session.PlayerSlot;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.common.ClientCommonPacketListener;
import net.neoforged.neoforge.network.handling.ClientPayloadContext;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * Wraps NeoForge custom payload main-thread work ({@link ClientPayloadContext#enqueueWork})
 * inside the owning secondary player's {@link ContextManager} scope.
 * <p>
 * Fixes world-time desync ({@code ClientboundCustomSetTimePayload}), auxiliary chunk light
 * updates ({@code AuxiliaryLightDataPayload}), data attachments ({@code SyncAttachmentsPayload}),
 * and modded NeoForge clientbound payloads that target {@code Minecraft.getInstance().level/player}.
 */
@Mixin(value = ClientPayloadContext.class, remap = false)
public abstract class ClientPayloadContextMixin {
    @Shadow
    @Final
    private ClientCommonPacketListener listener;

    @ModifyVariable(
            method = "enqueueWork(Ljava/lang/Runnable;)Ljava/util/concurrent/CompletableFuture;",
            at = @At("HEAD"),
            argsOnly = true
    )
    private Runnable tandem$wrapSecondaryRunnable(Runnable task) {
        if (!(this.listener instanceof ClientCommonPacketListenerImpl common)) {
            return task;
        }
        var connection = common.getConnection();
        PlayerSlot slot = tandem$resolveSecondarySlot();
        if (slot == null) {
            return task;
        }
        return () -> {
            if (SessionConnector.get().findSlotForConnection(connection).filter(s -> s == slot).isEmpty()) {
                return;
            }
            try (ContextManager.Scope ignored = ContextManager.push(slot, false)) {
                task.run();
            }
        };
    }

    @ModifyVariable(
            method = "enqueueWork(Ljava/util/function/Supplier;)Ljava/util/concurrent/CompletableFuture;",
            at = @At("HEAD"),
            argsOnly = true
    )
    private <T> Supplier<T> tandem$wrapSecondarySupplier(Supplier<T> task) {
        if (!(this.listener instanceof ClientCommonPacketListenerImpl common)) {
            return task;
        }
        var connection = common.getConnection();
        PlayerSlot slot = tandem$resolveSecondarySlot();
        if (slot == null) {
            return task;
        }
        return () -> {
            if (SessionConnector.get().findSlotForConnection(connection).filter(s -> s == slot).isEmpty()) {
                return null;
            }
            try (ContextManager.Scope ignored = ContextManager.push(slot, false)) {
                return task.get();
            }
        };
    }

    @Unique
    private PlayerSlot tandem$resolveSecondarySlot() {
        if (this.listener instanceof ClientCommonPacketListenerImpl common) {
            Optional<PlayerSlot> slotOpt = SessionConnector.get().findSlotForConnection(common.getConnection());
            if (slotOpt.isPresent() && !slotOpt.get().isPrimary()) {
                return slotOpt.get();
            }
        }
        return null;
    }
}

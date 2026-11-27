package dev.tandemcraft.mixin.core;

import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.network.SessionConnector;
import dev.tandemcraft.session.PlayerSlot;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

/**
 * Ensures packets dispatched on the client main thread for a secondary player's {@link Connection}
 * always execute inside that player's {@link ContextManager} scope.
 */
@Mixin(Connection.class)
public abstract class ConnectionMixin {
    @Inject(method = "genericsFtw", at = @At("HEAD"), cancellable = true)
    private static <T extends PacketListener> void tandem$wrapSecondaryPacketHandle(
            Packet<T> packet,
            PacketListener listener,
            CallbackInfo ci
    ) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || !mc.isSameThread()) {
            return;
        }
        // Check if listener belongs to a registered secondary slot and we are not already inside its scope
        PlayerSlot current = ContextManager.currentSlot();
        if (current != null && !current.isPrimary()) {
            return;
        }
        if (listener instanceof net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl commonListener) {
            Optional<PlayerSlot> slotOpt = SessionConnector.get().findSlotForConnection(commonListener.getConnection());
            if (slotOpt.isPresent() && !slotOpt.get().isPrimary()) {
                try (ContextManager.Scope ignored = ContextManager.push(slotOpt.get(), false)) {
                    @SuppressWarnings("unchecked")
                    T typed = (T) listener;
                    packet.handle(typed);
                }
                ci.cancel();
            }
        }
    }
}

package dev.tandemcraft.mixin.core;

import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.mixin.accessor.ClientHandshakePacketListenerAccessor;
import dev.tandemcraft.network.SessionConnector;
import dev.tandemcraft.session.PlayerSlot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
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
        Connection conn = tandem$extractConnection(listener);
        if (conn == null) {
            return;
        }
        Optional<PlayerSlot> slotOpt = SessionConnector.get().findSlotForConnection(conn);
        if (slotOpt.isEmpty() || slotOpt.get().isPrimary()) {
            return;
        }
        PlayerSlot targetSlot = slotOpt.get();
        if (ContextManager.currentSlot() == targetSlot) {
            return;
        }
        try (ContextManager.Scope ignored = ContextManager.push(targetSlot, false)) {
            @SuppressWarnings("unchecked")
            T typed = (T) listener;
            packet.handle(typed);
        }
        ci.cancel();
    }

    @Unique
    private static @Nullable Connection tandem$extractConnection(PacketListener listener) {
        if (listener instanceof ClientCommonPacketListenerImpl commonListener) {
            return commonListener.getConnection();
        }
        if (listener instanceof ClientHandshakePacketListenerImpl handshake) {
            return ((ClientHandshakePacketListenerAccessor) handshake).tandem$getConnection();
        }
        return null;
    }
}

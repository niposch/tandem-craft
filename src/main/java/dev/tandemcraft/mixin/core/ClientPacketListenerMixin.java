package dev.tandemcraft.mixin.core;

import dev.tandemcraft.context.ContextManager;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.client.sounds.MusicManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.UUID;

/**
 * Protects global host/audio singletons during secondary player login and dimension respawns.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    /**
     * Prevents secondary players joining a singleplayer world from overwriting the IntegratedServer's
     * host owner UUID.
     */
    @Redirect(
            method = "handleLogin",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/server/IntegratedServer;setUUID(Ljava/util/UUID;)V"
            )
    )
    private void tandem$keepPrimaryAsIntegratedServerOwner(IntegratedServer server, UUID uuid) {
        if (!ContextManager.isInSecondaryContext()) {
            server.setUUID(uuid);
        }
    }

    /**
     * Prevents a secondary player changing dimensions or respawning from abruptly stopping the host's music.
     */
    @Redirect(
            method = "handleRespawn",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/sounds/MusicManager;stopPlaying()V"
            )
    )
    private void tandem$keepMusicOnSecondaryRespawn(MusicManager musicManager) {
        if (!ContextManager.isInSecondaryContext()) {
            musicManager.stopPlaying();
        }
    }
}

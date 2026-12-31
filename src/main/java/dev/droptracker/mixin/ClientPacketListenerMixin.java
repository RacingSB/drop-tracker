package dev.droptracker.mixin;

import dev.droptracker.DropTrackerMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.world.entity.EntityEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerMixin {
    // HEAD because the handler removes the item entity. It also runs once on the network thread, which we skip.
    @Inject(method = "handleTakeItemEntity", at = @At("HEAD"))
    private void droptracker$pickup(ClientboundTakeItemEntityPacket packet, CallbackInfo ci) {
        if (Minecraft.getInstance().isSameThread()) {
            DropTrackerMod.tracker.onPickup(packet.getItemId(), packet.getPlayerId());
        }
    }

    @Inject(method = "handleDamageEvent", at = @At("RETURN"))
    private void droptracker$damage(ClientboundDamageEventPacket packet, CallbackInfo ci) {
        DropTrackerMod.tracker.onDamage(packet.entityId(), packet.sourceCauseId(), packet.sourceDirectId());
    }

    @Inject(method = "handleEntityEvent", at = @At("RETURN"))
    private void droptracker$death(ClientboundEntityEventPacket packet, CallbackInfo ci) {
        if (packet.getEventId() == EntityEvent.DEATH && Minecraft.getInstance().level != null) {
            DropTrackerMod.tracker.onDeath(packet.getEntity(Minecraft.getInstance().level));
        }
    }
}

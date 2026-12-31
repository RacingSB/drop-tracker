package dev.droptracker.mixin;

import dev.droptracker.DropTrackerMod;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MultiPlayerGameMode.class)
abstract class MultiPlayerGameModeMixin {
    @Inject(method = "attack", at = @At("HEAD"))
    private void droptracker$attack(Player player, Entity target, CallbackInfo ci) {
        DropTrackerMod.tracker.onAttack(target);
        DropTrackerMod.combat.onAttack(target);
    }
}

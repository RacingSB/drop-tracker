package dev.droptracker.mixin;

import dev.droptracker.DropTrackerMod;
import dev.droptracker.EnergyRing;
import dev.droptracker.Hud;
import dev.droptracker.Region;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.BossEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BossEvent.class)
abstract class BossEventMixin {
    @Unique
    private EnergyRing.Title droptracker$title;
    @Unique
    private Region.Title droptracker$region;
    @Unique
    private Hud.Title droptracker$hud;

    // LerpingBossEvent is the client's copy; a single-player server has its own BossEvents, which stay untouched.
    @Inject(method = "getName", at = @At("RETURN"), cancellable = true)
    private void droptracker$recolor(CallbackInfoReturnable<Component> cir) {
        if (!((Object) this instanceof LerpingBossEvent) || cir.getReturnValue() == null) return;
        if (droptracker$title == null) droptracker$title = new EnergyRing.Title();
        if (droptracker$region == null) droptracker$region = new Region.Title();
        if (droptracker$hud == null) droptracker$hud = new Hud.Title();
        DropTrackerMod.region.read(cir.getReturnValue(), droptracker$region);
        DropTrackerMod.hud.read(cir.getReturnValue(), droptracker$hud);
        cir.setReturnValue(DropTrackerMod.ring.apply(cir.getReturnValue(), droptracker$title));
    }
}

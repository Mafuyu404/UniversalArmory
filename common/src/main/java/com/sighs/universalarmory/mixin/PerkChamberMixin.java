package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.portable.ArmedHand;
import com.tacz.guns.entity.shooter.LivingEntityShoot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = LivingEntityShoot.class, remap = false)
abstract class PerkChamberMixin {
    @Shadow @Final private LivingEntity shooter;

    @Inject(method = "consumeAmmoFromPlayer", at = @At("HEAD"), cancellable = true)
    private void ua$chamber(int amount, ItemStack stack, boolean consume, CallbackInfo ci) {
        if (!ArmedHand.active(shooter)) return;
        ArmedHand.ammo(shooter, amount, true);
        ci.cancel();
    }
}

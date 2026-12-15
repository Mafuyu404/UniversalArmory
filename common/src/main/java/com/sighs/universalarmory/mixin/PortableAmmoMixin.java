package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.portable.ArmedHand;
import com.tacz.guns.item.ModernKineticGunScriptAPI;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ModernKineticGunScriptAPI.class, remap = false)
abstract class PortableAmmoMixin {
    @Shadow private LivingEntity shooter;

    @Inject(method = "consumeAmmoFromPlayer", at = @At("HEAD"), cancellable = true)
    private void portableTake(int count, CallbackInfoReturnable<Integer> result) {
        if (ArmedHand.active(shooter)) result.setReturnValue(ArmedHand.ammo(shooter, count, true));
    }

    @Inject(method = "hasAmmoToConsume", at = @At("HEAD"), cancellable = true)
    private void portableCheck(CallbackInfoReturnable<Boolean> result) {
        if (ArmedHand.active(shooter)) result.setReturnValue(ArmedHand.ammo(shooter, 1, false) > 0);
    }

    @Inject(method = {"isReloadingNeedConsumeAmmo", "isShootingNeedConsumeAmmo"}, at = @At("HEAD"), cancellable = true)
    private void portableConsume(CallbackInfoReturnable<Boolean> result) {
        if (ArmedHand.active(shooter)) result.setReturnValue(true);
    }
}

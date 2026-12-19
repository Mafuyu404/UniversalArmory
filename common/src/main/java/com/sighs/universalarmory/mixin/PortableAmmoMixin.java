package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.armory.PerkRuntime;
import com.sighs.universalarmory.armory.TaczPerks;
import com.sighs.universalarmory.portable.ArmedHand;
import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.item.ModernKineticGunScriptAPI;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ModernKineticGunScriptAPI.class, remap = false)
abstract class PortableAmmoMixin {
    @Shadow private LivingEntity shooter;
    @Shadow private ItemStack itemStack;
    @Unique private PerkRuntime.Volley ua$volley;

    @Inject(method = "lambda$shootOnce$2", at = @At(value = "INVOKE",
            target = "Lcom/tacz/guns/resource/pojo/data/gun/GunData;hasHeatData()Z"))
    private void ua$heat(CallbackInfoReturnable<Boolean> result) {
        ua$volley = null;
        PerkRuntime.afterShot(shooter, itemStack);
    }

    @Redirect(method = "lambda$shootOnce$2", at = @At(value = "INVOKE",
            target = "Lcom/tacz/guns/entity/EntityKineticBullet;applyShotgunDamageSpread(I)V"))
    private void ua$pellets(EntityKineticBullet bullet, int count) {
        bullet.applyShotgunDamageSpread(count);
        if (count <= 1 || !TaczPerks.installed(itemStack)) return;
        if (ua$volley == null) ua$volley = new PerkRuntime.Volley();
        ua$volley.attach(bullet);
    }

    @Redirect(method = "handleShootHeat", at = @At(value = "INVOKE",
            target = "Lcom/tacz/guns/resource/pojo/data/gun/GunHeatData;getHeatPerShot()F"))
    private float ua$heatCost(com.tacz.guns.resource.pojo.data.gun.GunHeatData heat) {
        return PerkRuntime.thermal(itemStack, heat.getHeatPerShot(), false);
    }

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

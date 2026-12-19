package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.armory.PerkRuntime;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.GunProperties;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = GunData.class, remap = false)
abstract class PerkRateMixin {
    @Inject(method = "getShootInterval", at = @At("RETURN"), cancellable = true)
    private void ua$spinUp(LivingEntity shooter, FireMode mode, ItemStack stack, CallbackInfoReturnable<Long> result) {
        int bonus = PerkRuntime.speedBonus(stack);
        if (bonus <= 0) return;
        var model = (GunData)(Object)this;
        var heat = model.getHeatData();
        if (!model.hasHeatData() || heat.getMaxRpmMod() <= heat.getMinRpmMod()) return;
        var cache = IGunOperator.fromLivingEntity(shooter).getCacheProperty();
        Integer cached = cache == null ? null : cache.getCache(GunProperties.ROUNDS_PER_MINUTE);
        int base = cached == null ? model.getRoundsPerMinute(mode) : Math.max(1, Math.min(1200, cached));
        float current = IGun.getIGunOrNull(stack).lerpRPM(stack);
        int rpm = (int)Math.min(base * heat.getMaxRpmMod(), base * current + bonus);
        if (rpm > 0) result.setReturnValue(Math.min(result.getReturnValue(), 60000L / rpm));
    }
}

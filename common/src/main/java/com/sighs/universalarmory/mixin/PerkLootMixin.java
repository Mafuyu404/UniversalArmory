package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.armory.PerkRuntime;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class PerkLootMixin implements PerkRuntime.LootContext {
    @Shadow private DamageSource lastDamageSource;
    @Unique private DamageSource ua$deathSource;

    @Inject(method = "dropAllDeathLoot", at = @At("HEAD"))
    private void ua$startLoot(DamageSource source, CallbackInfo ci) {
        ua$deathSource = source;
    }

    @Inject(method = "dropAllDeathLoot", at = @At("RETURN"))
    private void ua$endLoot(DamageSource source, CallbackInfo ci) {
        ua$deathSource = null;
    }

    @Override public DamageSource ua$deathSource() { return ua$deathSource; }

    @Override public DamageSource ua$swapSource(DamageSource source) {
        var previous = lastDamageSource;
        lastDamageSource = source;
        return previous;
    }
}

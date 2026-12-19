package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.armory.PerkRuntime;
import com.tacz.guns.item.ModernKineticGunItem;
import com.tacz.guns.resource.pojo.data.attachment.EffectData;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;

@Mixin(value = ModernKineticGunItem.class, remap = false)
abstract class PerkMeleeMixin {
    @Shadow private static void doPerLivingHurt(LivingEntity shooter, LivingEntity victim, float knockback,
                                                float damage, List<EffectData> effects) { throw new AssertionError(); }

    @Redirect(method = "doMelee", at = @At(value = "INVOKE", target = "Lcom/tacz/guns/item/ModernKineticGunItem;doPerLivingHurt(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/LivingEntity;FFLjava/util/List;)V"))
    private void ua$meleeTarget(LivingEntity shooter, LivingEntity victim, float knockback, float damage, List<EffectData> effects) {
        PerkRuntime.withMeleeTarget(shooter, victim, () -> doPerLivingHurt(shooter, victim, knockback, damage, effects));
    }
}

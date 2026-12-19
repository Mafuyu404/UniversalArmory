package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.portable.ArmedHand;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.gun.AbstractGunItem;
import com.tacz.guns.util.AttachmentDataUtils;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = AbstractGunItem.class, remap = false)
abstract class PortableGunMixin {
    @Inject(method = "useInventoryAmmo", at = @At("RETURN"), cancellable = true)
    private void ua$feed(ItemStack stack, CallbackInfoReturnable<Boolean> result) {
        if (!result.getReturnValueZ() && com.sighs.universalarmory.armory.PerkRuntime.inventoryFeed(stack)) {
            result.setReturnValue(true);
        }
    }

    @Inject(method = "canReload", at = @At("HEAD"), cancellable = true)
    private void portableReload(LivingEntity entity, ItemStack stack, CallbackInfoReturnable<Boolean> result) {
        if (!ArmedHand.active(entity)) return;
        var gun = (AbstractGunItem)(Object)this;
        var index = TimelessAPI.getCommonGunIndex(gun.getGunId(stack));
        result.setReturnValue(index.isPresent() && !gun.useInventoryAmmo(stack) && ArmedHand.ammo(entity, 1, false) > 0
                && gun.getCurrentAmmoCount(stack) < AttachmentDataUtils.getAmmoCountWithAttachment(stack, index.get().getGunData()));
    }

    @Inject(method = "hasInventoryAmmo", at = @At("HEAD"), cancellable = true)
    private void portableHas(LivingEntity entity, ItemStack stack, boolean check, CallbackInfoReturnable<Boolean> result) {
        if (ArmedHand.active(entity)) result.setReturnValue(ArmedHand.ammo(entity, 1, false) > 0);
    }
}

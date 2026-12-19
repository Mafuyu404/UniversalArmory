package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.armory.PerkRuntime;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.item.ModernKineticGunItem;
import com.tacz.guns.resource.pojo.data.gun.GunHeatData;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = ModernKineticGunItem.class, remap = false)
abstract class PerkCoolingMixin {
    @Redirect(method = {"tickNormal", "tickLocked"}, at = @At(value = "INVOKE",
            target = "Lcom/tacz/guns/resource/pojo/data/gun/GunHeatData;getCoolingMultiplier()F"))
    private float ua$cooling(GunHeatData heat, IGun gun, ItemStack stack, GunHeatData data, long timestamp) {
        return PerkRuntime.thermal(stack, heat.getCoolingMultiplier(), true);
    }
}

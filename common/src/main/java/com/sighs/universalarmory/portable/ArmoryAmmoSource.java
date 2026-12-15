package com.sighs.universalarmory.portable;

import com.sighs.universalarmory.armory.ArmoryStorage;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IGun;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.math.BigInteger;

public final class ArmoryAmmoSource {
    private ArmoryAmmoSource() { }

    public static ResourceLocation type(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null || gun.useDummyAmmo(stack)) return null;
        return TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).map(index -> index.getGunData().getAmmoId()).orElse(null);
    }

    public static int take(ArmoryStorage storage, ResourceLocation type, int amount, boolean commit) {
        if (storage == null || type == null || amount <= 0) return 0;
        int taken = 0;
        for (var entry : storage.entries()) {
            IAmmo ammo = IAmmo.getIAmmoOrNull(entry.prototype());
            if (ammo == null || !type.equals(ammo.getAmmoId(entry.prototype()))) continue;
            BigInteger count = entry.quantity().min(BigInteger.valueOf(amount - taken));
            if (!commit || storage.consume(entry.id(), count)) taken += count.intValueExact();
            if (taken == amount) break;
        }
        return taken;
    }
}

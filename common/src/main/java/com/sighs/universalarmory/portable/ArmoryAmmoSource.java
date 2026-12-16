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
        if (com.sighs.universalarmory.armory.ArmoryItemIdentity.isSuperbWarfareGun(stack)) {
            var ammo = com.sighs.universalarmory.armory.SbwProfile.read(stack).ammo();
            return ammo.isEmpty() ? null : com.sighs.universalarmory.armory.ArmoryItemIdentity.resourceId(ammo);
        }
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null || gun.useDummyAmmo(stack)) return null;
        return TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).map(index -> index.getGunData().getAmmoId()).orElse(null);
    }

    static void describe(net.minecraft.nbt.CompoundTag view, ArmoryStorage storage, ItemStack stack) {
        var id = type(stack);
        if (id == null || storage == null) return;
        var reserves = view.getCompound("Reserves");
        if (!reserves.contains(id.toString())) {
            reserves.putInt(id.toString(), take(storage, id, Integer.MAX_VALUE, false));
            view.put("Reserves", reserves);
        }
    }

    public static int take(ArmoryStorage storage, ResourceLocation type, int amount, boolean commit) {
        if (storage == null || type == null || amount <= 0) return 0;
        int taken = 0;
        for (var entry : storage.entries()) {
            var stack = entry.prototype();
            IAmmo ammo = IAmmo.getIAmmoOrNull(stack);
            if (type.getNamespace().equals("superbwarfare")) {
                if (!com.sighs.universalarmory.armory.ArmoryItemIdentity.isSuperbWarfareAmmo(stack)
                        || !type.equals(com.sighs.universalarmory.armory.ArmoryItemIdentity.resourceId(stack))
                        || !ItemStack.isSameItemSameTags(stack, new ItemStack(stack.getItem()))) continue;
            } else if (ammo == null || !type.equals(ammo.getAmmoId(stack))) continue;
            BigInteger count = entry.quantity().min(BigInteger.valueOf(amount - taken));
            if (!commit || storage.consume(entry.id(), count)) taken += count.intValueExact();
            if (taken == amount) break;
        }
        return taken;
    }
}

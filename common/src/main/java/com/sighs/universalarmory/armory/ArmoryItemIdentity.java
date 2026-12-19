package com.sighs.universalarmory.armory;

import com.sighs.universalarmory.template.GunConfigurationKey;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

public final class ArmoryItemIdentity {
    private ArmoryItemIdentity() {
    }

    public static String key(ItemStack stack) {
        if (IGun.getIGunOrNull(stack) != null) {
            var state = stack.getTagElement(TaczPerks.TAG);
            String key = GunConfigurationKey.of(stack);
            return state == null ? key : key + "|" + state.getCompound("GunData");
        }
        ItemStack normalized = stack.copy();
        normalized.setCount(1);
        return normalized.save(new CompoundTag()).toString();
    }

    public static ResourceLocation resourceId(ItemStack stack) {
        if (isSuperbWarfareGun(stack) || isSuperbWarfareAmmo(stack)) {
            return ForgeRegistries.ITEMS.getKey(stack.getItem());
        }
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun != null) {
            return gun.getGunId(stack);
        }
        IAmmo ammo = IAmmo.getIAmmoOrNull(stack);
        if (ammo != null) {
            return ammo.getAmmoId(stack);
        }
        IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
        return attachment != null ? attachment.getAttachmentId(stack) : ForgeRegistries.ITEMS.getKey(stack.getItem());
    }

    public static String resourceKey(ItemStack stack) {
        return "resource:" + kind(stack).name() + ":" + resourceId(stack);
    }

    public static Kind kind(ItemStack stack) {
        if (SbwPerks.isItem(stack)) return Kind.PERK;
        if (isSuperbWarfareGun(stack)) {
            return Kind.GUN;
        }
        if (isSuperbWarfareAmmo(stack)) {
            return Kind.AMMO;
        }
        if (IGun.getIGunOrNull(stack) != null) {
            return Kind.GUN;
        }
        if (IAmmo.getIAmmoOrNull(stack) != null) {
            return Kind.AMMO;
        }
        return IAttachment.getIAttachmentOrNull(stack) != null && !TaczFittings.virtual(stack) ? Kind.ATTACHMENT : Kind.OTHER;
    }

    public static String gunSource(ItemStack stack) {
        if (!ModList.get().isLoaded("superbwarfare") || !ModList.get().isLoaded("tacz") || kind(stack) != Kind.GUN) return "";
        return isSuperbWarfareGun(stack) ? "SBW" : "TaCZ";
    }

    public static boolean isSuperbWarfareGun(ItemStack stack) {
        if (!superbWarfareItem(stack)) return false;
        try {
            return stack.getItem().getClass().getClassLoader().loadClass(
                    "com.atsuishio.superbwarfare.item.gun.GunItem").isInstance(stack.getItem());
        } catch (ClassNotFoundException | LinkageError failure) {
            return false;
        }
    }

    public static boolean isSuperbWarfareAmmo(ItemStack stack) {
        if (!superbWarfareItem(stack)) {
            return false;
        }
        try {
            ClassLoader loader = stack.getItem().getClass().getClassLoader();
            Class<?> supplier = loader.loadClass("com.atsuishio.superbwarfare.item.ammo.AmmoSupplierItem");
            Class<?> box = loader.loadClass("com.atsuishio.superbwarfare.item.ammo.AmmoBoxItem");
            return supplier.isInstance(stack.getItem()) || box.isInstance(stack.getItem());
        } catch (ClassNotFoundException | LinkageError failure) {
            return false;
        }
    }

    private static boolean superbWarfareItem(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !ModList.get().isLoaded("superbwarfare")) {
            return false;
        }
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        return id != null && "superbwarfare".equals(id.getNamespace());
    }

    public enum Kind {
        GUN, AMMO, ATTACHMENT, OTHER, PERK
    }
}

package com.sighs.universalarmory.armory;

import com.sighs.universalarmory.gui.util.AttachmentUtils;
import com.sighs.universalarmory.util.PlainText;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.math.BigInteger;
import java.util.List;
import java.util.Objects;

public record ArmoryEntry(String key, ItemStack stack, BigInteger quantity,
                          List<String> inventoryIds, Origin origin, int recentOrder) {
    public ArmoryEntry {
        stack = stack.copy();
        stack.setCount(1);
        inventoryIds = List.copyOf(inventoryIds);
        Objects.requireNonNull(key);
        Objects.requireNonNull(quantity);
        Objects.requireNonNull(origin);
    }

    @Override
    public ItemStack stack() {
        return stack.copy();
    }

    public ArmoryItemIdentity.Kind kind() {
        return ArmoryItemIdentity.kind(stack);
    }

    public ResourceLocation resourceId() {
        return ArmoryItemIdentity.resourceId(stack);
    }

    public String name() {
        boolean gun = kind() == ArmoryItemIdentity.Kind.GUN;
        String hover = PlainText.strip(stack.getHoverName().getString());
        if (readable(hover)) {
            return (gun ? "" : sourceLabel()) + hover;
        }
        if (kind() == ArmoryItemIdentity.Kind.GUN && !ArmoryItemIdentity.isSuperbWarfareGun(stack)) {
            String localized = gunIndex() == null ? "" : PlainText.strip(net.minecraft.network.chat.Component
                    .translatable(gunIndex().getPojo().getName()).getString());
            if (readable(localized)) {
                return localized;
            }
        }
        IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
        if (attachment != null) {
            ResourceLocation id = attachment.getAttachmentId(stack);
            String localized = id == null ? "" : PlainText.strip(TimelessAPI.getCommonAttachmentIndex(id)
                    .map(index -> net.minecraft.network.chat.Component.translatable(index.getPojo().getName()).getString())
                    .orElse(""));
            if (readable(localized)) {
                return localized;
            }
        }
        ResourceLocation id = resourceId();
        String path = id == null ? "" : id.getPath().replace('_', ' ').strip();
        return (gun ? "" : sourceLabel()) + PlainText.strip(path.isEmpty() ? hover : path);
    }

    private String sourceLabel() {
        return kind() == ArmoryItemIdentity.Kind.PERK || ArmoryItemIdentity.isSuperbWarfareGun(stack) || ArmoryItemIdentity.isSuperbWarfareAmmo(stack)
                ? "[SBW] " : kind() == ArmoryItemIdentity.Kind.GUN || kind() == ArmoryItemIdentity.Kind.AMMO
                || kind() == ArmoryItemIdentity.Kind.ATTACHMENT ? "[TaCZ] " : "";
    }

    private static boolean readable(String name) {
        return name != null && !name.isBlank()
                && !name.startsWith("item.")
                && !name.startsWith("tacz:")
                && !name.contains("attachment.")
                && !name.contains(".name");
    }

    public String namespace() {
        ResourceLocation id = resourceId();
        return id == null ? "" : id.getNamespace();
    }

    public String type() {
        if (kind() == ArmoryItemIdentity.Kind.PERK) return SbwPerks.label(stack);
        if (ArmoryItemIdentity.isSuperbWarfareGun(stack)) {
            return SbwProfile.gunType(stack);
        }
        if (ArmoryItemIdentity.isSuperbWarfareAmmo(stack)) {
            return "SBW";
        }
        if (kind() == ArmoryItemIdentity.Kind.GUN) {
            return gunIndex() == null ? "" : gunIndex().getPojo().getType();
        }
        IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
        return attachment == null ? "" : attachment.getType(stack).name();
    }

    public String ammoId() {
        if (kind() == ArmoryItemIdentity.Kind.AMMO) {
            return Objects.toString(resourceId(), "");
        }
        if (ArmoryItemIdentity.isSuperbWarfareGun(stack)) {
            ItemStack ammo = SbwProfile.read(stack).ammo();
            return ammo.isEmpty() ? "" : String.valueOf(ArmoryItemIdentity.resourceId(ammo));
        }
        GunData data = gunData();
        return data == null ? "" : Objects.toString(data.getAmmoId(), "");
    }

    public int attachmentCount() {
        if (ArmoryItemIdentity.isSuperbWarfareGun(stack)) {
            try {
                int count = (int) SuperbWarfareAttachmentAdapter.slots(stack.copy()).stream().filter(slot -> slot.selected() != 0).count();
                if (stack.getTagElement("Perks") == null) return count;
                try { return count + SbwPerks.read(stack).picks().size(); }
                catch (IllegalArgumentException unavailable) { return count; }
            } catch (IllegalStateException unavailable) {
                return 0;
            }
        }
        if (kind() == ArmoryItemIdentity.Kind.GUN) {
            int count = AttachmentUtils.getAllAttachmentIds(stack).size();
            if (TaczPerks.installed(stack)) {
                try { count += SbwPerks.read(stack).picks().size(); }
                catch (IllegalArgumentException unavailable) { /* Still show physical attachments. */ }
            }
            return count;
        }
        return 0;
    }

    public boolean attachmentLocked() {
        IGun gun = IGun.getIGunOrNull(stack);
        return gun != null && gun.hasAttachmentLock(stack);
    }

    public GunData gunData() {
        CommonGunIndex index = gunIndex();
        return index == null ? null : index.getGunData();
    }

    private CommonGunIndex gunIndex() {
        IGun gun = IGun.getIGunOrNull(stack);
        ResourceLocation id = gun == null ? null : gun.getGunId(stack);
        return id == null ? null : TimelessAPI.getCommonGunIndex(id).orElse(null);
    }

    public enum Origin {
        INVENTORY, CATALOGUE, FAVORITE, RECENT, IMPORT
    }
}

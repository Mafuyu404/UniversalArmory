package com.sighs.universalarmory.armory;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.item.AttachmentItem;
import com.tacz.guns.util.DefaultGunAttachments;
import com.tacz.guns.util.SlotAdapterHelper;
import com.tacz.guns.util.VariantHelper;
import com.tacz.guns.util.VirtualOemAttachment;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class TaczFittings {
    private TaczFittings() {}

    private static final boolean EXTENDED = hasFittings();

    private static boolean hasFittings() {
        try {
            TimelessAPI.class.getMethod("getAllCommonSlotAdapterIndex");
            return true;
        } catch (NoSuchMethodException legacy) {
            return false;
        }
    }

    public record Setting(ResourceLocation adapter, ResourceLocation variant, boolean virtual) {}
    public record Choice(ResourceLocation id, String name, boolean selected, ItemStack preview) {}

    public static boolean virtual(ItemStack part) {
        return EXTENDED && !part.isEmpty() && VirtualOemAttachment.isMarked(part);
    }

    public static boolean builtin(ResourceLocation id) {
        return EXTENDED && VirtualOemAttachment.isBuiltinAttachment(id);
    }

    public static void defaults(ItemStack stack) {
        if (!EXTENDED) return;
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) return;
        DefaultGunAttachments.defaults(gun.getGunId(stack)).forEach((slot, id) -> {
            ItemStack part = AttachmentItemBuilder.create().setId(id).build();
            if (mark(stack, slot, part)) gun.installAttachment(stack, part);
        });
    }

    public static boolean mark(ItemStack stack, AttachmentType slot, ItemStack part) {
        if (!EXTENDED) return false;
        IGun gun = IGun.getIGunOrNull(stack);
        IAttachment item = IAttachment.getIAttachmentOrNull(part);
        if (gun == null || item == null || item.getType(part) != slot || !gun.allowAttachmentType(stack, slot)
                || !VirtualOemAttachment.isAllowedVirtualOem(gun.getGunId(stack), item.getAttachmentId(part), slot)
                || !gun.allowAttachment(stack, part)) return false;
        VirtualOemAttachment.mark(part);
        return true;
    }

    public static List<ItemStack> candidates(ItemStack stack, AttachmentType slot) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null || !gun.allowAttachmentType(stack, slot)) return List.of();
        var parts = new LinkedHashMap<ResourceLocation, ItemStack>();
        if (EXTENDED) {
            var builtIn = TimelessAPI.getCommonGunIndex(gun.getGunId(stack))
                    .map(index -> index.getGunData().getBuiltInAttachments().get(slot)).orElse(null);
            if (builtIn != null) for (var id : builtIn.getAttachments()) {
                var part = AttachmentItemBuilder.create().setId(id).build();
                if (mark(stack, slot, part)) parts.put(id, part);
            }
        }
        for (var part : AttachmentItem.fillItemCategory(slot)) {
            var item = IAttachment.getIAttachmentOrNull(part);
            if (item != null && gun.allowAttachment(stack, part)) {
                var id = item.getAttachmentId(part);
                if (!builtin(id)) parts.putIfAbsent(id, part);
            }
        }
        return List.copyOf(parts.values());
    }

    public static Map<AttachmentType, Setting> settings(ItemStack stack) {
        if (!EXTENDED) return Map.of();
        var result = new EnumMap<AttachmentType, Setting>(AttachmentType.class);
        var gun = IGun.getIGunOrNull(stack);
        for (var slot : AttachmentType.values()) {
            if (slot == AttachmentType.NONE) continue;
            var part = gun.getAttachment(stack, slot);
            var adapter = SlotAdapterHelper.getSlotAdapter(stack, slot);
            var variant = VariantHelper.getVariant(part);
            if (adapter != null || variant != null || virtual(part))
                result.put(slot, new Setting(adapter, variant, virtual(part)));
        }
        return Map.copyOf(result);
    }

    public static void adapter(ItemStack stack, AttachmentType slot, Setting setting) {
        var id = setting == null ? null : setting.adapter();
        if (setting != null && !EXTENDED) throw new IllegalArgumentException("此配置需要 TaCZ 1.2.0");
        if (!EXTENDED) return;
        if (id == null) {
            SlotAdapterHelper.removeSlotAdapter(stack, slot);
        } else {
            if (!IGun.getIGunOrNull(stack).allowAttachmentType(stack, slot)
                    || !SlotAdapterHelper.isSlotAdapterAvailable(stack, slot, id))
                throw new IllegalArgumentException("转接座与枪械不兼容：" + id);
            SlotAdapterHelper.setSlotAdapter(stack, slot, id);
        }
    }

    public static void configure(ItemStack stack, AttachmentType slot, ItemStack part, Setting setting) {
        var item = IAttachment.getIAttachmentOrNull(part);
        if (item == null || slot != item.getType(part)) throw new IllegalArgumentException("配件槽位不匹配");
        var id = item.getAttachmentId(part);
        if (setting != null && setting.virtual()) {
            if (!mark(stack, slot, part)) throw new IllegalArgumentException("非该枪原厂件：" + id);
        } else if (builtin(id)) {
            throw new IllegalArgumentException("原厂件不可作为普通配件安装：" + id);
        }
        var variant = setting == null ? null : setting.variant();
        if (variant != null) {
            var index = TimelessAPI.getCommonAttachmentVariantIndex(variant).orElse(null);
            if (index == null || !index.appliesTo(id)) throw new IllegalArgumentException("配件变体不匹配：" + variant);
        }
        setVariant(part, variant);
    }

    private static void setVariant(ItemStack part, ResourceLocation id) {
        if (!EXTENDED) return;
        if (id == null) VariantHelper.removeVariant(part);
        else VariantHelper.setVariant(part, id);
    }

    public static void updateVariant(ItemStack stack, AttachmentType slot, ItemStack part, Setting setting) {
        if (!EXTENDED || part.isEmpty()) return;
        var id = setting == null ? null : setting.variant();
        if (Objects.equals(id, VariantHelper.getVariant(part))) return;
        setVariant(part, id);
        IGun.getIGunOrNull(stack).installAttachment(stack, part);
    }

    public static List<Choice> choices(ItemStack stack, AttachmentType slot, boolean adapters) {
        if (!EXTENDED) return List.of();
        var gun = IGun.getIGunOrNull(stack);
        var part = gun.getAttachment(stack, slot);
        var names = new LinkedHashMap<ResourceLocation, String>();
        if (adapters) {
            for (var entry : SlotAdapterHelper.getAvailableSlotAdapters(stack, slot))
                names.put(entry.getKey(), entry.getValue().getPojo().getName());
        } else if (!part.isEmpty()) {
            var id = gun.getAttachmentId(stack, slot);
            for (var entry : TimelessAPI.getAllCommonAttachmentVariantIndex())
                if (entry.getValue().appliesTo(id)) names.put(entry.getKey(), entry.getValue().getPojo().getName());
        }
        if (names.isEmpty()) return List.of();
        var current = adapters ? SlotAdapterHelper.getSlotAdapter(stack, slot) : VariantHelper.getVariant(part);
        var result = new java.util.ArrayList<Choice>();
        var ids = new java.util.ArrayList<>(names.keySet());
        ids.add(0, null);
        for (var id : ids) {
            var copy = stack.copy();
            if (adapters) {
                adapter(copy, slot, new Setting(id, null, false));
                if (!part.isEmpty() && !gun.allowAttachment(copy, part)) continue;
            } else {
                var next = part.copy();
                setVariant(next, id);
                gun.installAttachment(copy, next);
            }
            result.add(new Choice(id, names.get(id), Objects.equals(current, id), copy));
        }
        return result.size() > 1 ? result : List.of();
    }
}

package com.sighs.universalarmory.gui;

import com.sighs.universalarmory.armory.ArmoryAttachmentPool;
import com.sighs.universalarmory.armory.SuperbWarfareAttachmentAdapter;
import com.sighs.universalarmory.armory.ArmoryItemIdentity;
import com.sighs.universalarmory.gui.util.AttachmentUtils;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.item.AttachmentItem;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;

public record AttachmentWorkspace(List<Slot> slots, String notice) {
    public sealed interface Slot permits Physical, Variant {
        String label();
        String id();
    }

    public record Physical(AttachmentType type, ResourceLocation effective) implements Slot {
        public String label() { return ArmoryAttachmentPool.slotLabel(type); }
        public String id() { return type.name(); }
        public boolean empty() { return effective == null || "empty".equals(effective.getPath()); }
        List<ItemStack> candidates(ItemStack shown) {
            return AttachmentItem.fillItemCategory(type).stream()
                    .filter(item -> AttachmentUtils.canAttach(shown, item)).toList();
        }
    }

    public record Variant(String id, String label, int selected, List<Integer> choices) implements Slot {
        public String name(int value) { return value == 0 ? "原装" : "方案 " + value; }
        public ItemStack preview(ItemStack shown, int value) {
            ItemStack copy = shown.copy();
            return SuperbWarfareAttachmentAdapter.apply(copy, id, value) ? copy : ItemStack.EMPTY;
        }
    }

    public static AttachmentWorkspace of(ItemStack shown) {
        if (ArmoryItemIdentity.isSuperbWarfareGun(shown)) {
            try {
                return new AttachmentWorkspace(SuperbWarfareAttachmentAdapter.slots(shown.copy()).stream()
                        .<Slot>map(s -> new Variant(s.id(), s.label(), s.selected(), s.choices())).toList(),
                        "该枪械当前没有可编辑的 SBW 槽位。");
            } catch (IllegalStateException unavailable) {
                return new AttachmentWorkspace(List.of(), unavailable.getMessage());
            }
        }
        GunEntry gun = new GunEntry(0, shown);
        return new AttachmentWorkspace(gun.getSupportedSlotTypes().stream()
                .<Slot>map(type -> new Physical(type, gun.getSlot(type).getEffectiveId())).toList(),
                "该枪械没有可改装槽位。");
    }
}

package com.sighs.universalarmory.gui;

import com.sighs.universalarmory.armory.ArmoryAttachmentPool;
import com.sighs.universalarmory.armory.SuperbWarfareAttachmentAdapter;
import com.sighs.universalarmory.armory.ArmoryItemIdentity;
import com.sighs.universalarmory.armory.TaczFittings;
import com.tacz.guns.api.item.attachment.AttachmentType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;

public record AttachmentWorkspace(List<Slot> slots, String notice) {
    public record Leveled(com.sighs.universalarmory.armory.SbwPerks.Type type,
                          com.sighs.universalarmory.armory.SbwPerks.State state) implements Slot {
        public String id() { return "PERK_" + type; }
        public String label() { return type.label + (pick() == null ? "" : " " + pick().level()); }
        public com.sighs.universalarmory.armory.SbwPerks.Pick pick() { return state.picks().get(type); }
        public String summary() { return pick() == null ? "未安装" : pick().stack().getHoverName().getString() + "  Lv." + pick().level(); }
    }
    public sealed interface Slot permits Physical, Variant, Leveled {
        String label();
        String id();
    }

    public record FittingGroup(String label, String reset, List<TaczFittings.Choice> choices) {
        public String name(TaczFittings.Choice choice) {
            if (choice.id() == null) return reset;
            return choice.name() == null || choice.name().isBlank() ? choice.id().getPath()
                    : Component.translatableWithFallback(choice.name(), choice.id().getPath()).getString();
        }
    }

    public record Physical(AttachmentType type, ResourceLocation effective) implements Slot {
        public String label() { return ArmoryAttachmentPool.slotLabel(type); }
        public String id() { return type.name(); }
        public boolean empty() { return effective == null || "empty".equals(effective.getPath()); }
        public List<FittingGroup> fittings(ItemStack shown) {
            var groups = new java.util.ArrayList<FittingGroup>();
            for (boolean adapter : new boolean[]{true, false}) {
                var choices = TaczFittings.choices(shown, type, adapter);
                if (!choices.isEmpty()) groups.add(new FittingGroup(adapter ? "转接座" : "变体", adapter ? "直装" : "默认", choices));
            }
            return groups;
        }
        List<ItemStack> candidates(ItemStack shown) {
            return TaczFittings.candidates(shown, type);
        }
    }

    public record Variant(String id, String label, String bonePrefix, int selected, List<Integer> choices, ResourceLocation model) implements Slot {
        public String name(int value) { return value == 0 ? "原装" : "方案 " + value; }
        public ItemStack preview(ItemStack shown, int value) {
            ItemStack copy = shown.copy();
            return SuperbWarfareAttachmentAdapter.apply(copy, id, value) ? copy : ItemStack.EMPTY;
        }
        public String bone(int value) { return bonePrefix + value; }
    }

    public static AttachmentWorkspace of(ItemStack shown) {
        if (ArmoryItemIdentity.isSuperbWarfareGun(shown)) {
            try {
                var slots = new java.util.ArrayList<Slot>();
                for (var s : SuperbWarfareAttachmentAdapter.slots(shown.copy()))
                    slots.add(new Variant(s.id(), s.label(), s.bonePrefix(), s.selected(), s.choices(), ArmoryItemIdentity.resourceId(shown)));
                try {
                    var state = com.sighs.universalarmory.armory.SbwPerks.read(shown);
                    for (var type : state.choices().keySet())
                        if (!state.choices().get(type).isEmpty() || state.picks().containsKey(type)) slots.add(new Leveled(type, state));
                } catch (IllegalArgumentException unavailable) { return new AttachmentWorkspace(slots, unavailable.getMessage()); }
                return new AttachmentWorkspace(slots, "该枪械当前没有可编辑的 SBW 槽位。");
            } catch (IllegalStateException unavailable) {
                return new AttachmentWorkspace(List.of(), unavailable.getMessage());
            }
        }
        GunEntry gun = new GunEntry(0, shown);
        var slots = new java.util.ArrayList<Slot>();
        for (var type : gun.getSupportedSlotTypes()) slots.add(new Physical(type, gun.getSlot(type).getEffectiveId()));
        if (com.sighs.universalarmory.armory.TaczPerks.enabled() && com.tacz.guns.api.item.IGun.getIGunOrNull(shown) != null) {
            try {
                var state = com.sighs.universalarmory.armory.SbwPerks.read(shown);
                for (var type : state.choices().keySet())
                    if (!state.choices().get(type).isEmpty() || state.picks().containsKey(type)) slots.add(new Leveled(type, state));
            } catch (IllegalArgumentException unavailable) { return new AttachmentWorkspace(slots, unavailable.getMessage()); }
        }
        return new AttachmentWorkspace(slots, "该枪械没有可改装槽位。");
    }
}

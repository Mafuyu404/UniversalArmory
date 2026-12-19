package com.sighs.universalarmory.gui;

import com.sighs.universalarmory.armory.SbwPerks.Pick;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import java.util.*;
import java.util.function.BiConsumer;

public record PerkEditor(AttachmentWorkspace.Leveled slot, ItemStack shown, CompoundTag snapshot, String query) {
    public String caption() {
        int free = slot.state().free();
        if (legacy()) return slot.summary() + " · 旧配置，仅可拆卸或替换";
        return slot.summary() + "   ·   " + (free < 0 ? "缺 " + -free + " 点" : "余 " + free + " / " + slot.state().total() + " 点");
    }
    private boolean legacy() {
        return slot.pick() != null && !slot.state().choices().get(slot.type()).contains(slot.pick().item());
    }
    public void controls(BiConsumer<String, ItemStack> add) {
        Pick current = slot.pick();
        if (current == null) return;
        if (legacy()) {
            add.accept("拆卸", slot.state().preview(shown, slot.type(), null));
            return;
        }
        int level = current.level();
        int max = Math.min(20, level + slot.state().free());
        add.accept("最低", level > 1 ? preview(1) : null);
        add.accept("−", level > 1 ? preview(level - 1) : null);
        add.accept("+", level < max ? preview(level + 1) : null);
        add.accept("最高", level < max ? preview(max) : null);
        add.accept("拆卸", slot.state().preview(shown, slot.type(), null));
    }
    private ItemStack preview(int level) {
        return slot.state().preview(shown, slot.type(), new Pick(slot.pick().item(), level));
    }
    public static String tooltip(ItemStack icon) {
        return icon.getTooltipLines(net.minecraft.client.Minecraft.getInstance().player,
                net.minecraft.world.item.TooltipFlag.NORMAL).stream().map(net.minecraft.network.chat.Component::getString)
                .collect(java.util.stream.Collectors.joining("\n"));
    }
    public record Choice(ItemStack icon, String name, String status, boolean selected, boolean available, ItemStack preview) {}
    public List<Choice> choices() {
        var stock = snapshot.getCompound("PerkStock");
        var rows = new ArrayList<Choice>();
        for (var id : slot.state().choices().get(slot.type())) {
            var pick = new Pick(id, 1);
            var icon = pick.stack();
            String name = icon.getHoverName().getString();
            if (!(name + id).toLowerCase(Locale.ROOT).contains(query.strip().toLowerCase(Locale.ROOT))) continue;
            boolean selected = slot.pick() != null && id.equals(slot.pick().item());
            String count = stock.getString(id.toString());
            String status = selected ? "已选  Lv." + slot.pick().level() : count.isEmpty() ? "缺货 · 可预览" : "可用 ×" + count;
            try {
                rows.add(new Choice(icon, name, status, selected, selected || !count.isEmpty(), selected ? shown : slot.state().preview(shown, slot.type(), pick)));
            } catch (IllegalArgumentException incompatible) {
                org.slf4j.LoggerFactory.getLogger(PerkEditor.class).debug("Cannot preview {}", id, incompatible);
            }
        }
        rows.sort(Comparator.comparingInt(c -> c.selected ? 0 : c.available ? 1 : 2));
        return rows;
    }
}

package com.sighs.universalarmory.portable.client;

import com.sighs.apricityui.init.Element;
import com.sighs.universalarmory.armory.ArmoryAttachmentPool;
import com.sighs.universalarmory.armory.ArmoryEntry;
import com.sighs.universalarmory.favorite.Favorites;
import com.sighs.universalarmory.gui.StatComparison;
import com.sighs.universalarmory.template.GunTemplateCodecs;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;
import static com.sighs.universalarmory.portable.client.KitView.*;

final class Workshop {
    private final Desk d;
    private final PortableScreen ui;
    private final ItemStack original, shown;
    private final IGun gun;
    private final ArmoryEntry entry;
    private final boolean locked;
    private Element chart;
    Workshop(Desk desk) {
        d = desk; ui = d.ui;
        original = ItemStack.of(ui.state.getCompound("Gun"));
        shown = ui.draft.isEmpty() ? original : ui.draft;
        gun = IGun.getIGunOrNull(original);
        entry = KitView.gun(original);
        locked = entry.attachmentLocked() || ui.state.getBoolean("Busy");
    }
    void model(Element parent) {
        var caption = d.box(parent, "row");
        d.text(caption, "eyebrow stretch", label(entry.type()) + "   /   " + code(entry));
        d.text(caption, "value", locked ? "已锁定" : ui.sandbox ? "自由预览" : ui.draft.isEmpty() ? "当前配置" : "未提交");
        d.text(parent, "headline", entry.name());
        d.art(d.platform(parent), shown);
        d.text(parent, "tag", "当前  " + amount(original) + "     /     库内  " + ui.state.getInt("Ammo") + "     /     配件  " + KitView.gun(shown).attachmentCount());
    }
    void stats(Element parent) { chart = d.box(parent, "column chart"); compare(shown); }
    private void compare(ItemStack other) {
        if (chart == null) return;
        chart.setInnerHTML("");
        for (var metric : StatComparison.between(entry, other)) {
            var row = d.box(chart, "row metric");
            d.text(row, "tag metricName", metric.label());
            var track = d.box(row, "track stretch");
            d.box(track, "fill").setAttribute("style", "width:" + metric.percent() + "%");
            d.text(row, "reading", String.format(Locale.ROOT, "%.2f", metric.value()));
            if (metric.change() != 0) d.text(row, metric.improved() ? "gain" : "loss", String.format(Locale.ROOT, "%+.2f", metric.change()));
        }
    }
    void tools(Element parent) {
        var tools = d.box(parent, "wrap tools");
        var codec = GunTemplateCodecs.share();
        var favorites = Favorites.global();
        d.button(tools, "应用预装", () -> operation("apply-code", "", "", codec.exportCode(shown, "portable")), true).setDisabled(locked || ui.draft.isEmpty() || ui.sandbox);
        d.button(tools, ui.sandbox ? "退出预览" : "自由预览", () -> {
            if (ui.sandbox) ui.draft = ui.saved;
            else { ui.saved = ui.draft; ui.draft = shown.copy(); }
            ui.sandbox = !ui.sandbox;
        });
        d.button(tools, "重置", () -> ui.draft = ItemStack.EMPTY);
        d.button(tools, "补充", () -> operation("reload", "", "", "")).setDisabled(locked || !ui.draft.isEmpty() || ui.sandbox);
        d.button(tools, favorites.containsFavorite(shown) ? "取消收藏" : "收藏", () -> {
            if (favorites.containsFavorite(shown)) favorites.removeFavorite(shown); else favorites.addFavorite(shown);
        });
        d.button(tools, "复制配置码", () -> { ui.mc.keyboardHandler.setClipboard(codec.exportCode(shown, "portable")); ui.hint = "已复制"; });
        d.button(tools, "粘贴预览", () -> {
            var imported = codec.createPreviewStack(codec.importCode(ui.mc.keyboardHandler.getClipboard()));
            if (IGun.getIGunOrNull(imported) == null || !gun.getGunId(original).equals(gun.getGunId(imported))) throw new IllegalArgumentException("配置型号不匹配");
            ui.draft = imported;
        });
    }
    void sockets(Element parent) {
        d.text(parent, "title", "配件管理");
        var tabs = d.box(parent, "wrap sockets");
        for (var type : AttachmentType.values()) {
            if (type == AttachmentType.NONE || !gun.allowAttachmentType(shown, type)) continue;
            if (ui.slot.isEmpty()) ui.slot = type.name();
            var installed = gun.getAttachment(shown, type);
            var tab = d.box(tabs, "row socket" + (ui.slot.equals(type.name()) ? " on" : ""));
            if (present(installed)) d.art(tab, installed);
            d.text(tab, "", label(type.name()));
            tab.addEventListener("click", e -> ui.act(() -> { ui.slot = type.name(); ui.sources = ui.query = ""; }));
        }
    }
    private boolean present(ItemStack item) {
        return !item.isEmpty() && !"tacz:empty".equals(String.valueOf(com.sighs.universalarmory.armory.ArmoryItemIdentity.resourceId(item)));
    }
    void pool(Element parent) {
        if (ui.slot.isEmpty()) { d.text(parent, "tag", "没有兼容槽位"); return; }
        AttachmentType slot = AttachmentType.valueOf(ui.slot);
        ItemStack installed = gun.getAttachment(shown, slot);
        if (present(installed)) {
            var line = d.box(parent, "row installed");
            d.art(line, installed);
            d.text(line, "stretch cut", name(installed));
            d.button(line, "预拆", () -> ui.draft = preview(slot, ItemStack.EMPTY));
            d.button(line, "拆卸", () -> operation("uninstall", "", "", "")).setDisabled(locked || ui.sandbox || !ui.draft.isEmpty());
        }
        var tools = d.box(parent, "row");
        var search = d.add(tools, "input", "field stretch", "");
        search.setAttribute("placeholder", "兼容配件 / ID");
        search.setValue(ui.query);
        d.button(tools, "筛选", () -> ui.query = search.getValue().strip());
        var list = d.scroll(parent, "pool" + ui.slot + ui.query, "pool stretch");
        for (Tag value : ui.state.getList("Options", Tag.TAG_COMPOUND)) {
            var option = (CompoundTag)value;
            if (!ui.slot.equals(option.getString("Type"))) continue;
            String id = option.getString("Id");
            var item = ArmoryAttachmentPool.stack(id);
            if (!(name(item) + id).toLowerCase(Locale.ROOT).contains(ui.query.toLowerCase(Locale.ROOT))) continue;
            var row = d.box(list, "wrap part");
            d.art(row, item);
            var meta = d.box(row, "column stretch");
            d.text(meta, "cut", name(item));
            d.text(meta, "tag", "闲置 " + option.getLong("Idle") + "   占用 " + option.getLong("Occupied") + "   散件 " + option.getLong("Loose"));
            row.addEventListener("mouseenter", e -> compare(preview(slot, item)));
            row.addEventListener("mouseleave", e -> compare(shown));
            d.button(row, "预装", () -> ui.draft = preview(slot, item));
            if (option.getBoolean("Installed")) { d.text(row, "value", "已装"); continue; }
            if (locked || ui.sandbox || !ui.draft.isEmpty()) continue;
            if (option.getLong("Idle") > 0) d.button(row, "安装", () -> operation("install", id, "auto", ""), true);
            var sources = option.getList("Sources", Tag.TAG_COMPOUND);
            if (sources.isEmpty()) continue;
            d.button(row, "来源", () -> ui.sources = id.equals(ui.sources) ? "" : id);
            if (ui.sources.equals(id)) for (Tag source : sources) {
                CompoundTag from = (CompoundTag)source;
                var line = d.box(list, "row source");
                d.art(line, ItemStack.of(from.getCompound("Item")));
                String title = from.getString("Label");
                d.text(line, "stretch", title);
                d.button(line, "转移", () -> ui.ask("从「" + title + "」转移此配件？", () -> operation("install", id, from.getString("Location"), "")));
            }
        }
    }
    private ItemStack preview(AttachmentType slot, ItemStack replacement) {
        var next = shown.copy();
        gun.unloadAttachment(next, slot);
        if (!replacement.isEmpty()) gun.installAttachment(next, replacement.copy());
        return next;
    }
    private void operation(String action, String id, String source, String code) {
        var op = new CompoundTag();
        op.putString("Slot", ui.slot); op.putString("Attachment", id);
        op.putString("Source", source); op.putString("Code", code);
        ui.send(action, packet -> { packet.putString("Id", ui.focus); packet.put("Operation", op); });
    }
}

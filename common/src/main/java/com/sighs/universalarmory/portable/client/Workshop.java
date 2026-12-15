package com.sighs.universalarmory.portable.client;

import com.sighs.apricityui.init.Document;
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
    private final ItemStack original;
    private final IGun gun;
    private final ArmoryEntry entry;
    private final boolean locked;
    private Element chart;
    Workshop(Desk desk) {
        d = desk; ui = d.ui;
        original = ItemStack.of(ui.state.getCompound("Gun"));
        gun = IGun.getIGunOrNull(original);
        entry = KitView.gun(original);
        locked = entry.attachmentLocked() || gun.hasAttachmentLock(original) || ui.state.getBoolean("Busy");
    }
    void model(Element parent) {
        var caption = d.box(parent, "row");
        d.text(caption, "eyebrow stretch", label(entry.type()));
        d.text(caption, "value", locked ? "已锁定" : "当前配置");
        d.text(parent, "headline", entry.name());
        d.art(d.platform(parent), original);
        var line = d.box(parent, "row");
        d.text(line, "tag", "当前  " + amount(original) + "     /     备弹  " + ui.state.getInt("Ammo"));
        d.parts(line, entry);
    }
    void stats(Element parent) { chart = d.box(parent, "column chart"); compare(original); }
    private void compare(ItemStack other) {
        if (chart == null) return;
        chart.setInnerHTML("");
        for (var metric : StatComparison.between(entry, other)) {
            var row = d.box(chart, "row metric");
            d.text(row, "tag metricName", metric.label());
            var track = d.box(row, "track stretch");
            d.box(track, "fill").setAttribute("style", "width:" + metric.percent() + "%");
            d.text(row, "reading", String.format(Locale.ROOT, "%.2f", metric.value()));
            d.text(row, "reading " + (metric.improved() ? "gain" : "loss"), metric.change() == 0 ? "" : String.format(Locale.ROOT, "%+.2f", metric.change()));
        }
    }
    void tools(Element parent) {
        var tools = d.box(parent, "wrap tools");
        d.button(tools, "补充", () -> operation("reload", "", "")).setDisabled(locked);
        favorite(tools, original, false);
        d.button(tools, "复制配置码", () -> {
            ui.mc.keyboardHandler.setClipboard(GunTemplateCodecs.share().exportCode(original, "portable"));
            ui.hint = "已复制";
        });
    }
    private void favorite(Element row, ItemStack item, boolean compact) {
        var favorites = Favorites.global();
        boolean marked = favorites.containsFavorite(item);
        d.button(row, compact ? marked ? "★" : "☆" : marked ? "取消收藏" : "收藏", () -> {
            if (marked) favorites.removeFavorite(item); else favorites.addFavorite(item);
        });
    }
    void sockets(Element parent) {
        d.text(parent, "title", "配件管理");
        var tabs = d.box(parent, "wrap sockets");
        for (var type : AttachmentType.values()) {
            if (type == AttachmentType.NONE || !gun.allowAttachmentType(original, type)) continue;
            if (ui.slot.isEmpty()) ui.slot = type.name();
            var installed = gun.getAttachment(original, type);
            var tab = d.box(tabs, "row socket" + (ui.slot.equals(type.name()) ? " on" : ""));
            if (!installed.isEmpty() && !"tacz:empty".equals(String.valueOf(gun.getAttachmentId(original, type)))) d.art(tab, installed);
            d.text(tab, "", label(type.name()));
            tab.addEventListener("click", e -> ui.act(() -> { ui.slot = type.name(); ui.sources = ui.query = ""; }));
        }
    }
    void pool(Element parent) {
        if (ui.slot.isEmpty()) { d.text(parent, "tag", "没有兼容槽位"); return; }
        AttachmentType slot = AttachmentType.valueOf(ui.slot);
        var tools = d.box(parent, "row");
        var search = d.add(tools, "input", "field stretch", "");
        search.setAttribute("placeholder", "兼容配件 / ID");
        search.setValue(ui.query);
        d.button(tools, "筛选", () -> ui.query = search.getValue().strip());
        var list = d.scroll(parent, "pool" + ui.slot + ui.query, "pool stretch");
        int matches = 0;
        for (Tag value : ui.state.getList("Options", Tag.TAG_COMPOUND)) {
            var option = (CompoundTag)value;
            if (!ui.slot.equals(option.getString("Type"))) continue;
            String id = option.getString("Id");
            var item = ArmoryAttachmentPool.stack(id);
            if (!(name(item) + id).toLowerCase(Locale.ROOT).contains(ui.query.toLowerCase(Locale.ROOT))) continue;
            matches++;
            boolean installed = option.getBoolean("Installed");
            long idle = option.getLong("Idle");
            var sources = option.getList("Sources", Tag.TAG_COMPOUND);
            String state = installed ? "equipped" : locked ? "off" : idle > 0 ? "free" : sources.isEmpty() ? "off" : "taken";
            var row = d.box(list, "row part " + state + (Favorites.global().containsFavorite(item) ? " starred" : ""));
            d.art(row, item);
            var meta = d.box(row, "column stretch");
            d.text(meta, "cut", name(item));
            d.text(meta, "tag", switch (state) {
                case "equipped" -> locked ? "已装 · 锁定" : "✓ 已装 · 点击卸下";
                case "free" -> "可用  " + idle + "   /   点击安装";
                case "taken" -> "占用中 · 选择来源";
                default -> locked ? "锁定" : option.getLong("Occupied") > 0 ? "占用中 · 不可转移" : "不可用";
            });
            favorite(row, item, true);
            row.addEventListener("mouseenter", e -> Document.runWithContext(d.document, () -> {
                var next = original.copy();
                gun.unloadAttachment(next, slot);
                if (!installed) gun.installAttachment(next, item.copy());
                compare(next);
            }));
            row.addEventListener("mouseleave", e -> Document.runWithContext(d.document, () -> compare(original)));
            if (locked || state.equals("off")) continue;
            row.addEventListener("click", e -> ui.act(() -> {
                if (installed) operation("uninstall", "", "");
                else if (idle > 0) operation("install", id, "auto");
                else ui.sources = id.equals(ui.sources) ? "" : id;
            }));
            if (state.equals("taken") && ui.sources.equals(id)) for (Tag source : sources) {
                CompoundTag from = (CompoundTag)source;
                var line = d.box(list, "row source");
                d.art(line, ItemStack.of(from.getCompound("Item")));
                String title = from.getString("Label").replaceFirst(" · #[a-zA-Z0-9]+$", "");
                d.text(line, "stretch", title);
                d.button(line, "转移", () -> ui.ask("从「" + title + "」转移此配件？", () -> operation("install", id, from.getString("Location"))));
            }
        }
        if (matches == 0) d.text(list, "tag", "没有匹配的配件");
    }
    private void operation(String action, String id, String source) {
        var op = new CompoundTag();
        op.putString("Slot", ui.slot); op.putString("Attachment", id); op.putString("Source", source);
        ui.send(action, packet -> { packet.putString("Id", ui.focus); packet.put("Operation", op); });
    }
}

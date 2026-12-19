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
        locked = entry.attachmentLocked() || ui.state.getBoolean("Busy");
    }
    void model(Element parent) {
        var caption = d.box(parent, "row");
        d.text(caption, "eyebrow stretch", label(entry.type()));
        var shown = ui.draftState == ui.state && ui.perkDraft != null ? ui.perkDraft : original;
        d.text(caption, "value", locked ? "已锁定" : shown != original ? "预装中" : "当前配置");
        d.text(parent, "headline", entry.name());
        d.art(d.platform(parent), shown);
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
        d.button(tools, "补充", () -> operation("reload", "", "")).setDisabled(locked || entry.ammoId().isBlank());
        d.button(tools, "导入配置码", () -> {
            String code = ui.mc.keyboardHandler.getClipboard().strip();
            if (code.isBlank() || code.length() > 65536) throw new IllegalArgumentException("剪贴板中的配置码无效");
            var codec = GunTemplateCodecs.armory();
            var template = codec.importCode(code, original);
            var preview = com.sighs.universalarmory.armory.ArmoryItemIdentity.isSuperbWarfareGun(original)
                    ? com.sighs.universalarmory.template.ArmoryTemplateService.previewOn(original, template)
                    : codec.createPreviewStack(template, original);
            if (preview.getItem() != original.getItem() || !entry.resourceId().equals(KitView.gun(preview).resourceId()))
                throw new IllegalArgumentException("配置码与当前型号不匹配");
            confirmCode(code, "剪贴板配置");
        }).setDisabled(locked);
        var selected = ui.draftState == ui.state && ui.perkDraft != null ? ui.perkDraft : original;
        favorite(tools, selected, false);
        d.button(tools, "复制配置码", () -> {
            ui.mc.keyboardHandler.setClipboard(GunTemplateCodecs.share().exportCode(selected, "portable"));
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
    private void stage(ItemStack candidate) {
        ui.draftState = ui.state;
        ui.perkDraft = candidate;
    }
    void sockets(Element parent) {
        d.text(parent, "title", "配件管理");
        var tabs = d.box(parent, "wrap sockets");
        if (ui.draftState != ui.state) ui.perkDraft = null;
        workspace = com.sighs.universalarmory.gui.AttachmentWorkspace.of(ui.perkDraft == null ? original : ui.perkDraft);
        if (workspace.slots().stream().noneMatch(s -> s.id().equals(ui.slot))) {
            ui.slot = workspace.slots().isEmpty() ? "" : workspace.slots().get(0).id();
        }
        for (var socket : workspace.slots()) {
            var tab = d.box(tabs, "row socket" + (ui.slot.equals(socket.id()) ? " on" : ""));
            if (socket instanceof com.sighs.universalarmory.gui.AttachmentWorkspace.Physical physical) {
                var installed = gun.getAttachment(original, physical.type());
                if (!installed.isEmpty() && !physical.empty()) d.art(tab, installed);
            }
            d.text(tab, "", socket.label());
            tab.addEventListener("click", e -> ui.act(() -> { ui.slot = socket.id(); ui.sources = ui.query = ""; }));
        }
    }
    private com.sighs.universalarmory.gui.AttachmentWorkspace workspace;

    private void variants(Element list, com.sighs.universalarmory.gui.AttachmentWorkspace.Variant slot) {
        int matches = 0;
        for (int value : slot.choices()) {
            String title = slot.label() + " · " + slot.name(value);
            if (!(title + slot.id() + value).toLowerCase(Locale.ROOT).contains(ui.query.toLowerCase(Locale.ROOT))) continue;
            boolean selected = value == slot.selected();
            var shown = ui.perkDraft == null ? original : ui.perkDraft;
            var candidate = selected ? shown : slot.preview(shown, value);
            if (candidate.isEmpty()) continue;
            matches++;
            var row = d.box(list, "row part " + (selected ? "equipped" : locked ? "off" : "free"));
            com.sighs.universalarmory.apricity.element.SbwPartElement.append(d.document, row, slot, value, "profile");
            var meta = d.box(row, "column stretch");
            d.text(meta, "cut", title);
            d.text(meta, "tag", selected ? "当前配置" : locked ? "锁定" : "点击确认更换");
            favorite(row, candidate, true);
            row.addEventListener("mouseenter", e -> Document.runWithContext(d.document, () -> compare(candidate)));
            row.addEventListener("mouseleave", e -> Document.runWithContext(d.document, () -> compare(original)));
            if (!locked && !selected) row.addEventListener("click", e -> ui.act(() -> confirm(candidate, title)));
        }
        if (matches == 0) d.text(list, "tag", "没有匹配的方案");
    }

    private void confirm(ItemStack candidate, String title) {
        confirmCode(GunTemplateCodecs.share().exportCode(candidate, "portable"), title);
    }
    private void confirmCode(String code, String title) {
        String focus = ui.focus;
        ui.ask("应用「" + title + "」到 " + entry.name() + "？", () -> {
            if (!focus.equals(ui.focus)) throw new IllegalArgumentException("库存已变化，请重新选择");
            var op = new CompoundTag();
            op.putString("Code", code);
            ui.send("apply-code", packet -> { packet.putString("Id", focus); packet.put("Operation", op); });
        });
    }

    void pool(Element parent) {
        if (ui.slot.isEmpty()) { d.text(parent, "tag", workspace.notice()); return; }
        var tools = d.box(parent, "row");
        var search = d.add(tools, "input", "field stretch", "");
        search.setAttribute("placeholder", ui.slot.startsWith("PERK_") ? "兼容模组 / ID" : "兼容配件 / ID");
        search.setValue(ui.query);
        d.button(tools, "筛选", () -> ui.query = search.getValue().strip());
        var list = d.scroll(parent, "pool" + ui.slot + ui.query, "pool stretch");
        var selected = workspace.slots().stream().filter(s -> s.id().equals(ui.slot)).findFirst().orElseThrow();
        if (selected instanceof com.sighs.universalarmory.gui.AttachmentWorkspace.Variant variant) {
            variants(list, variant);
            return;
        }
        if (selected instanceof com.sighs.universalarmory.gui.AttachmentWorkspace.Leveled perk) {
            var shown = ui.draftState == ui.state && ui.perkDraft != null ? ui.perkDraft : original;
            compare(shown);
            var bar = d.box(list, "wrap tools");
            var editor = new com.sighs.universalarmory.gui.PerkEditor(perk, shown, ui.state, ui.query);
            d.text(bar, "value", editor.caption());
            editor.controls((label, candidate) -> d.button(bar, label, () -> stage(candidate)).setDisabled(locked || candidate == null));
            if (shown != original) {
                d.button(bar, "应用预装", () -> confirm(shown, "模组预装")).setDisabled(locked || perk.state().free() < 0);
                d.button(bar, "撤销", () -> ui.perkDraft = null);
            }
            for (var choice : editor.choices()) {
                var row = d.box(list, "row part " + (choice.selected() ? "equipped" : locked || !choice.available() ? "off" : "free"));
                row.setAttribute("title", com.sighs.universalarmory.gui.PerkEditor.tooltip(choice.icon()));
                d.art(row, choice.icon());
                var meta = d.box(row, "column stretch");
                d.text(meta, "cut", choice.name());
                d.text(meta, "tag", choice.status());
                favorite(row, choice.icon(), true);
                row.addEventListener("mouseenter", e -> Document.runWithContext(d.document, () -> compare(choice.preview())));
                row.addEventListener("mouseleave", e -> Document.runWithContext(d.document, () -> compare(shown)));
                if (!locked && !choice.selected()) row.addEventListener("click", e -> ui.act(() -> stage(choice.preview())));
            }
            return;
        }
        var physical = (com.sighs.universalarmory.gui.AttachmentWorkspace.Physical) selected;
        AttachmentType slot = physical.type();
        for (var group : physical.fittings(original)) {
            var bar = d.box(list, "wrap tools");
            d.text(bar, "value", group.label());
            for (var choice : group.choices()) {
                String name = group.name(choice);
                d.button(bar, (choice.selected() ? "✓ " : "") + name, () -> confirm(choice.preview(), name))
                        .setDisabled(locked || choice.selected());
            }
        }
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
                case "free" -> "原厂件".equals(option.getString("Reason")) ? "原厂件 · 点击安装" : "可用  " + idle + "   /   点击安装";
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

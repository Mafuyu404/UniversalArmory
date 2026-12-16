package com.sighs.universalarmory.portable.client;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.universalarmory.armory.ArmoryAttachmentPool;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import net.minecraft.world.item.ItemStack;

final class SignalDesk extends Desk {
    SignalDesk(Document doc, PortableScreen ui) { super(doc, ui); }

    @Override void shell(Element root) {
        var head = box(root, "row telemetry");
        insignia(head);
        text(head, "brand", "SIGNAL");
        text(head, "serial stretch", "03   //   " + title());
        nav(head);
        content(scroll(root, "signal" + ui.page, "split stretch signalBody"));
    }

    private void modules(Element parent, ItemStack stack, boolean compact) {
        var api = IGun.getIGunOrNull(stack);
        var strip = box(parent, compact ? "row stockStrip" : "wrap stockModules");
        if (api == null) {
            var workspace = com.sighs.universalarmory.gui.AttachmentWorkspace.of(stack);
            for (var slot : workspace.slots()) {
                if (!(slot instanceof com.sighs.universalarmory.gui.AttachmentWorkspace.Variant v)) continue;
                var cell = box(strip, (compact ? "row stockSocket" : "row stockModule") + (v.selected() == 0 ? "" : " filled"));
                cell.setAttribute("title", v.label() + " / " + v.name(v.selected()));
                text(cell, "tag", v.label() + " " + (compact ? v.selected() : v.name(v.selected())));
            }
            if (workspace.slots().isEmpty()) text(strip, "tag", workspace.notice());
            return;
        }
        int slots = 0;
        for (var type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) continue;
            var id = api.getAttachmentId(stack, type);
            boolean builtin = id == null || "tacz:empty".equals(id.toString());
            if (builtin) id = api.getBuiltInAttachmentId(stack, type);
            boolean filled = id != null && !"tacz:empty".equals(id.toString());
            if (!filled && !api.allowAttachmentType(stack, type)) continue;
            slots++;
            String title = label(type.name());
            var part = filled ? ArmoryAttachmentPool.stack(id.toString()) : ItemStack.EMPTY;
            String caption = !filled ? "空槽" : part.isEmpty() ? id.getPath() : name(part);
            if (filled && builtin) title += " · 内置";
            var cell = box(strip, (compact ? "row stockSocket" : "row stockModule") + (filled ? " filled" : ""));
            cell.setAttribute("title", title + " / " + caption);
            if (!part.isEmpty()) art(cell, part);
            else text(cell, compact ? "tag" : "vacant", compact ? label(type.name()) : "—");
            if (!compact) {
                var info = box(cell, "column stretch");
                text(info, "tag", title);
                text(info, "cut", caption);
            }
        }
        if (slots == 0) text(strip, "tag", "无配件槽");
    }

    private Element stockRow(Element parent, ItemStack item, String style) {
        var entry = gun(item);
        var row = box(parent, style + " row weapon");
        art(row, item);
        var copy = box(row, "column stretch stockCopy");
        var head = box(copy, "row");
        text(head, "stockName stretch cut", entry.name());
        parts(head, entry);
        text(copy, "stockFacts cut", label(entry.type()) + "   /   当前 " + amount(item) + "   /   " + reserve(item));
        modules(copy, item, true);
        return row;
    }

    @Override void actions(Element parent, Choice choice) {
        if (!kit && choice.gun()) modules(parent, choice.item(), false);
        super.actions(parent, choice);
    }

    @Override Element tile(Element parent, ItemStack item, String caption, String count, String style) {
        boolean weapon = isGun(item);
        if (!kit && weapon) return stockRow(parent, item, style);
        boolean slot = style.startsWith("slot");
        var row = box(parent, style + (weapon ? " weapon" : " goods") + (slot && weapon ? " column" : " row"));
        if (slot && weapon) {
            var cap = box(row, "row cap");
            text(cap, "tag stretch", caption); parts(cap, gun(item));
        }
        art(row, item);
        var info = box(row, slot && weapon ? "row cap" : "column stretch");
        if (slot && !weapon) text(info, "tag", caption);
        text(info, "cut stretch", name(item));
        if (weapon) {
            text(info, "tag", reserve(item));
            if (!slot) parts(row, gun(item));
        } else text(info, "value", count.isEmpty() ? amount(item) : count);
        return row;
    }

    @Override void compose(Element body) {
        var catalog = box(body, "column signalList");
        text(catalog, "eyebrow", "01   /   来源目录");
        filters(catalog); browse(catalog, false); pager(catalog);
        if (kit) {
            var rack = box(body, "column stretch ledger");
            rackHeader(rack); rows(rack); controls(rack);
        }
        var monitor = scroll(body, "monitor", "column monitor");
        text(monitor, "eyebrow", kit ? "03   /   检查器" : "02   /   库存详情");
        inspect(monitor);
        links(monitor);
    }

    @Override void detail(Element body, Workshop w) {
        var list = box(body, "column signalList");
        w.sockets(list); w.pool(list);
        var center = scroll(body, "detail", "column stretch monitor");
        w.model(center); w.stats(center); w.tools(center);
    }

    @Override void settings(Element body, Preferences prefs) {
        prefs.keys(scroll(body, "keys", "column stretch"));
        var visual = scroll(body, "appearance", "column stretch monitor");
        prefs.visual(visual, false); prefs.visual(visual, true);
        var sync = scroll(body, "sync", "column commands");
        prefs.collect(sync); prefs.save(sync);
    }
}

package com.sighs.universalarmory.portable.client;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.tacz.guns.api.item.IGun;
import net.minecraft.world.item.ItemStack;

final class SignalDesk extends Desk {
    SignalDesk(Document doc, PortableScreen ui) { super(doc, ui); }

    @Override void shell(Element root) {
        var head = box(root, "row telemetry");
        insignia(head);
        text(head, "brand", "SIGNAL");
        text(head, "serial stretch", "03   //   " + title());
        text(head, "value", link);
        content(scroll(root, "signal" + ui.page, "split stretch signalBody"));
        var dock = box(root, "wrap dock");
        nav(dock);
        text(dock, "tag stretch", status());
    }

    @Override Element tile(Element parent, ItemStack item, String caption, String count, String style) {
        boolean weapon = IGun.getIGunOrNull(item) != null;
        boolean slot = style.startsWith("slot");
        var row = box(parent, style + (weapon ? " weapon" : " goods") + (slot ? " column" : " row"));
        if (slot) text(row, "tag", caption);
        art(row, item);
        var info = box(row, "column stretch");
        text(info, "cut", name(item));
        if (weapon && !slot) {
            var model = gun(item);
            text(info, "tag cut", code(model) + "   /   " + model.attachmentCount() + " 件");
        }
        if (!count.isEmpty() || !weapon) text(row, "value", count.isEmpty() ? amount(item) : count);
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
        text(monitor, "eyebrow", "03   /   检查器");
        inspect(monitor);
        links(monitor);
    }

    @Override void detail(Element body, Workshop w) {
        var list = box(body, "column signalList");
        w.sockets(list); w.pool(list);
        var center = scroll(body, "detail", "column stretch monitor");
        w.model(center); w.tools(center);
        w.stats(box(body, "column commands"));
    }

    @Override void settings(Element body, Preferences prefs) {
        prefs.keys(scroll(body, "keys", "column stretch"));
        var visual = scroll(body, "appearance", "column stretch monitor");
        prefs.visual(visual, false); prefs.visual(visual, true);
        var sync = scroll(body, "sync", "column commands");
        prefs.collect(sync); prefs.save(sync);
    }
}

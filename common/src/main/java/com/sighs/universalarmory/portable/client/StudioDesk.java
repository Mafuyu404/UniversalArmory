package com.sighs.universalarmory.portable.client;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.tacz.guns.api.item.IGun;
import net.minecraft.world.item.ItemStack;

final class StudioDesk extends Desk {
    StudioDesk(Document doc, PortableScreen ui) { super(doc, ui); }

    @Override void shell(Element root) {
        var bar = box(root, "row studioBar");
        insignia(bar);
        text(bar, "brand", "便携武装");
        text(bar, "serial stretch", "FIELD  /  01");
        nav(bar);
        content(scroll(root, "studio" + ui.page, "stretch split"));
        var footer = box(root, "row footer");
        text(footer, "tag stretch", status());
        if (kit) text(footer, "value", link);
    }

    @Override Element tile(Element parent, ItemStack item, String caption, String count, String style) {
        boolean weapon = IGun.getIGunOrNull(item) != null;
        var card = box(parent, style + (weapon ? " weapon column" : " goods row"));
        if (weapon) {
            var entry = gun(item);
            var cap = box(card, "row cap");
            text(cap, "tag stretch", count.isEmpty() ? caption : label(entry.type()));
            text(cap, "hash", code(entry));
            art(card, item);
            var foot = box(card, "row");
            text(foot, "cut stretch", entry.name());
            text(foot, "value", count.isEmpty() ? "◇" + entry.attachmentCount() : count);
        } else {
            art(card, item);
            var info = box(card, "column stretch");
            text(info, "tag", caption);
            text(info, "cut", name(item));
            text(info, "value", count.isEmpty() ? amount(item) : count);
        }
        return card;
    }

    @Override void compose(Element body) {
        if (kit) {
            var rack = box(body, "column studioRail");
            rackHeader(rack);
            rows(rack);
            controls(rack);
        }
        var catalog = box(body, "column stretch catalog");
        if (kit) inspect(box(catalog, "row showcase"));
        filters(catalog);
        browse(catalog, kit);
        pager(catalog);
        if (!kit) inspect(scroll(body, "inspection", "column inspector"));
    }

    @Override void detail(Element body, Workshop w) {
        var main = scroll(body, "stats", "column studioRail studioStats");
        w.model(main); w.stats(main); w.tools(main);
        var right = box(body, "column stretch catalog");
        w.sockets(right); w.pool(right);
    }

    @Override void settings(Element body, Preferences prefs) {
        var visual = scroll(body, "appearance", "column studioRail");
        prefs.visual(visual, false); prefs.visual(visual, true); prefs.save(visual);
        var input = scroll(body, "keys", "column stretch catalog");
        prefs.keys(input); prefs.collect(input);
    }
}

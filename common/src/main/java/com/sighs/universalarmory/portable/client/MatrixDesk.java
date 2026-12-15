package com.sighs.universalarmory.portable.client;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.tacz.guns.api.item.IGun;
import net.minecraft.world.item.ItemStack;

final class MatrixDesk extends Desk {
    MatrixDesk(Document doc, PortableScreen ui) { super(doc, ui); }
    @Override void shell(Element root) {
        var top = box(root, "row");
        insignia(top);
        text(top, "brand", "GRID  /  09");
        text(top, "serial stretch", title());
        nav(top);
        content(scroll(root, "matrix" + ui.page, "column stretch frame"));
    }
    @Override Element tile(Element parent, ItemStack item, String caption, String count, String style) {
        boolean gun = IGun.getIGunOrNull(item) != null;
        var card = box(parent, style + (gun ? " weapon column" : " goods column"));
        var top = box(card, "row cap");
        text(top, "tag stretch", style.startsWith("slot") || !gun ? caption : label(gun(item).type()));
        text(top, "value", gun ? reserve(item) : count.isEmpty() ? amount(item) : count);
        art(card, item);
        var foot = box(card, "row cap");
        text(foot, "cut stretch", name(item));
        if (gun) parts(foot, gun(item));
        return card;
    }
    @Override void compose(Element body) {
        var columns = box(body, "split stretch");
        if (kit) {
            var left = box(columns, "column matrixSlots");
            rackHeader(left);
            rows(left); controls(left);
        }
        var stock = box(columns, "column stretch catalog");
        filters(stock);
        if (kit) text(stock, "tag", "单击引用至 " + address(ui.selected) + "    /    右键打开枪械详情");
        browse(stock, kit); pager(stock);
        if (!kit) inspect(scroll(columns, "inspection", "column inspector"));
    }
    @Override void detail(Element body, Workshop w) {
        var upper = box(body, "split");
        w.model(box(upper, "column stretch"));
        var panel = box(upper, "column stretch");
        w.stats(panel); w.tools(panel);
        w.sockets(body); w.pool(body);
    }
    @Override void settings(Element body, Preferences prefs) {
        prefs.visual(body, false); prefs.visual(body, true);
        var split = box(body, "split");
        prefs.keys(box(split, "column stretch")); prefs.collect(box(split, "column stretch"));
        prefs.save(body);
    }
}

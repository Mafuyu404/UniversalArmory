package com.sighs.universalarmory.portable.client;

import com.sighs.apricityui.ApricityUI;
import com.sighs.apricityui.element.Canvas;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.universalarmory.portable.Loadout;
import com.tacz.guns.api.item.IGun;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

import static com.sighs.universalarmory.portable.client.PortableClient.*;

public final class ArmedDisplay extends KitView {
    private static Document overlay;
    private static CompoundTag previous;
    private static int lastTheme, lastHover, lastWidth, lastHeight;
    private static long generation;
    private static boolean expanded;
    private static Element pointer;
    private static int radius;
    private final int[] occupied = rows();

    private ArmedDisplay() { super(overlay, view); }
    public static void close() {
        if (overlay != null && overlay.isActive()) overlay.remove();
        overlay = null; previous = null; pointer = null;
    }
    public static void update() {
        if (!active() || Minecraft.getInstance().options.hideGui) { close(); return; }
        if (overlay == null || !overlay.isActive()) {
            overlay = ApricityUI.createDocument("portable/overlay.html");
            previous = null;
        }
        if (overlay == null || overlay.getElementById("display") == null) return;
        int width = (int)overlay.getViewportSize().width(), height = (int)overlay.getViewportSize().height();
        if (lastTheme != hudTheme || expanded != wheel() || lastHover != hover || !view.equals(previous)
                || generation != overlay.getRefreshGeneration() || width != lastWidth || height != lastHeight) {
            lastTheme = hudTheme; expanded = wheel(); lastHover = hover; previous = view;
            generation = overlay.getRefreshGeneration(); lastWidth = width; lastHeight = height;
            radius = Math.max(70, Math.min(360, Math.min(width, height) * 42 / 100));
            Document.runWithContext(overlay, () -> new ArmedDisplay().render());
        }
        if (pointer != null) place(pointer, lastWidth / 2 + dx * radius / 100, lastHeight / 2 + dy * radius / 100, 12, 12);
    }
    private static void place(Element el, double x, double y, int w, int h) {
        el.setAttribute("style", "position:absolute;left:" + (int)(x - w / 2.0) + "px;top:" + (int)(y - h / 2.0) + "px;width:" + w + "px;height:" + h + "px");
    }
    private void render() {
        Element root = document.getElementById("display");
        root.setInnerHTML("");
        pointer = null;
        root.setAttribute("class", "kit theme" + hudTheme + (expanded ? " shade" : ""));
        if (expanded) { ring(root); return; }
        ItemStack item = stack(current);
        switch (hudTheme) {
            case 0 -> {
                var queue = box(root, "column queue");
                for (int r : occupied) {
                    int i = r == current / 3 ? current : Loadout.preferred(data, r);
                    var row = box(queue, "row strip" + (i == current ? " live" : ""));
                    text(row, "index", address(i));
                    thumbnail(row, i);
                    if (i == current) details(row, i);
                }
                shortcuts(queue);
            }
            case 1 -> {
                var bar = box(root, "row belt");
                for (int r : occupied) {
                    int i = r == current / 3 ? current : Loadout.preferred(data, r);
                    var cell = box(bar, "column token" + (i == current ? " live" : ""));
                    thumbnail(cell, i);
                    text(cell, "index", address(i));
                }
                var focus = box(root, "column score");
                details(focus, current); shortcuts(focus);
            }
            case 2 -> {
                var left = box(root, "column systems");
                text(left, "tag", "快捷指令");
                shortcuts(left);
                var right = box(root, "column readout");
                var marks = box(right, "row");
                for (int r : occupied) text(marks, r == current / 3 ? "value" : "tag", "0" + (r + 1));
                var line = box(right, "row");
                if (!item.isEmpty()) art(line, item);
                details(line, current);
                alternatives(right, current);
            }
        }
    }
    private void thumbnail(Element parent, int index) {
        var item = stack(index);
        if (item.isEmpty()) text(parent, "tag", "不可用"); else art(parent, item);
    }
    private void details(Element parent, int index) {
        var stack = stack(index);
        var body = box(parent, "column summary");
        text(body, "cut", name(stack));
        text(body, "counter", amount(stack) + (IGun.getIGunOrNull(stack) != null && index == current ? "  /  " + data.getInt("Ammo") : ""));
    }
    private void shortcuts(Element parent) {
        var actions = box(parent, hudTheme == 2 ? "column keys" : "row keys");
        for (int i = 1; i <= 3; i++) {
            int index = Loadout.find(data, i == 2 ? "Melee" : "Throw");
            var line = box(actions, "row");
            text(line, i == 1 || ready(index) ? "value" : "tag", PortableClient.label(i));
            text(line, "tag", i == 1 ? "轮盘" : i == 2 ? "近战" : "投掷");
            if (hudTheme == 2 && i != 1 && ready(index)) thumbnail(line, index);
        }
    }
    private void alternatives(Element parent, int index) {
        var line = box(parent, "row alternatives");
        for (int n = index / 3 * 3; n < index / 3 * 3 + 3; n++) {
            if (!Loadout.cell(data, n).isEmpty()) text(line, n == index ? "value" : "tag", address(n));
        }
    }
    private void ring(Element root) {
        if (occupied.length == 0) return;
        int r = radius, x = lastWidth / 2, y = lastHeight / 2;
        Canvas face = new Canvas(document);
        face.setWidth(r * 2); face.setHeight(r * 2);
        place(face, x, y, r * 2, r * 2);
        root.append(face);
        var ctx = face.getContext("2d");
        String accent = switch (hudTheme) { case 0 -> "#ffb442"; case 1 -> "#80adff"; default -> "#54f4c9"; };
        for (int tick = 0; tick < 96; tick++) {
            double a = tick * Math.PI / 48;
            double inner = r * (tick % 8 == 0 ? .396 : .428);
            ctx.beginPath();
            ctx.moveTo(r + inner * Math.cos(a), r + inner * Math.sin(a));
            ctx.lineTo(r + r * .45 * Math.cos(a), r + r * .45 * Math.sin(a));
            ctx.setLineWidth(tick % 8 == 0 ? 3 : 1);
            ctx.setStrokeStyle(tick % 8 == 0 ? accent : "rgba(203,229,239,.55)");
            ctx.stroke();
        }
        double step = Math.PI * 2 / occupied.length;
        for (int k = 0; k < occupied.length; k++) {
            int row = occupied[k];
            boolean over = hover >= 0 && hover / 3 == row;
            int i = over ? hover : Loadout.preferred(data, row);
            double angle = k * step - Math.PI / 2;
            double half = step * .5 - .015;
            double dist = r * .73;
            if (hudTheme == 0) {
                ctx.beginPath();
                ctx.arc(r, r, r - 3, angle - half, angle + half);
                ctx.arc(r, r, r * .47, angle + half, angle - half, true);
                ctx.closePath();
                ctx.setFillStyle(over ? "#996525" : "rgba(18,27,35,0.88)"); ctx.fill();
                ctx.setStrokeStyle(over ? "#ffc668" : "#65717b"); ctx.setLineWidth(2); ctx.stroke();
            } else if (hudTheme == 1) {
                dist = r * .76;
                ctx.beginPath(); ctx.moveTo(r, r); ctx.lineTo(r + Math.cos(angle) * dist, r + Math.sin(angle) * dist);
                ctx.setStrokeStyle(over ? "#56baff" : "rgba(255,255,255,0.35)"); ctx.setLineWidth(over ? 6 : 2); ctx.stroke();
            } else {
                for (int j = 0; j < 3; j++) {
                    ctx.beginPath(); ctx.arc(r, r, r * (.88 + j * .04), angle - half, angle + half);
                    ctx.setStrokeStyle(over ? "#54ffde" : "#477784"); ctx.setLineWidth(j == 0 ? 4 : 1); ctx.stroke();
                }
                dist = r * .68;
            }
            var tile = box(root, "column sector" + (over ? " live" : ""));
            int w = Math.min(163, (int)(r * .48)), h = Math.min(102, (int)(r * .35));
            place(tile, x + Math.cos(angle) * dist, y + Math.sin(angle) * dist, w, h);
            thumbnail(tile, i);
            text(tile, "index", address(i));
        }
        int i = hover < 0 ? current : hover;
        var center = box(root, "column core");
        place(center, x, y, (int)(r * .78), (int)(r * .78));
        if (hover < 0) text(center, "tag", "松开取消");
        else text(center, "value", Loadout.cell(data, i).contains("Slot") ? "背包物品" : "军械库");
        details(center, i);
        alternatives(center, i);
        if (hudTheme == 2 && lastWidth > 1100) {
            var inspect = box(root, "column systems");
            thumbnail(inspect, i); text(inspect, "tag", "滚轮切换备选");
        }
        pointer = box(root, "pointer");
    }
}

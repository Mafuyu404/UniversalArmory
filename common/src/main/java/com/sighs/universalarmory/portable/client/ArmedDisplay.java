package com.sighs.universalarmory.portable.client;

import com.sighs.apricityui.ApricityUI;
import com.sighs.apricityui.element.Canvas;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.universalarmory.portable.Loadout;
import com.tacz.guns.api.item.IGun;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import static com.sighs.universalarmory.portable.client.PortableClient.*;

public final class ArmedDisplay extends KitView {
    private static Document overlay;
    private static CompoundTag previous;
    private static int lastTheme, lastHover, width, height, radius;
    private static long generation, until;
    private static boolean expanded, bar, nearby, special, gunStatus;
    private static Element pointer;
    private static CombatHud combat;

    private ArmedDisplay() { super(overlay, view); }
    public static void close() {
        if (overlay != null && overlay.isActive()) overlay.remove();
        overlay = null; previous = null; pointer = null; combat = null;
    }
    public static void update() {
        if (!active() || Minecraft.getInstance().options.hideGui) { close(); return; }
        if (overlay == null || !overlay.isActive()) {
            overlay = ApricityUI.createDocument("portable/overlay.html");
            previous = null;
        }
        if (overlay == null || overlay.getElementById("display") == null) return;
        var size = overlay.getViewportSize();
        if (previous == null || previous.getInt("Current") != current) until = System.nanoTime() + 2_000_000_000L;
        boolean visible = !quickHudOnChange || System.nanoTime() < until;
        if (visible != bar || nearby != quickHudNearbyOnly || special != showSpecialHud || gunStatus != showGunStatusHud || lastTheme != hudTheme
                || expanded != wheel() || lastHover != hover || !view.equals(previous)
                || generation != overlay.getRefreshGeneration() || width != (int)size.width() || height != (int)size.height()) {
            bar = visible; nearby = quickHudNearbyOnly; special = showSpecialHud; gunStatus = showGunStatusHud;
            lastTheme = hudTheme; expanded = wheel(); lastHover = hover; previous = view;
            generation = overlay.getRefreshGeneration(); width = (int)size.width(); height = (int)size.height();
            radius = Math.max(70, Math.min(360, Math.min(width, height) * 42 / 100));
            Document.runWithContext(overlay, () -> {
                var root = overlay.getElementById("display");
                root.setInnerHTML("");
                pointer = null; combat = null;
                root.setAttribute("class", "kit theme" + hudTheme + (expanded ? " shade" : ""));
                if (expanded) new ArmedDisplay().ring(root);
                else combat = new CombatHud(overlay, root, bar, gunStatus);
            });
        }
        if (combat != null) Document.runWithContext(overlay, combat::update);
        if (pointer != null) place(pointer, width / 2 + dx * radius / 100, height / 2 + dy * radius / 100, 12, 12);
    }
    private static void place(Element el, double x, double y, int w, int h) {
        el.setAttribute("style", "position:absolute;left:" + (int)(x - w / 2.0) + "px;top:" + (int)(y - h / 2.0) + "px;width:" + w + "px;height:" + h + "px");
    }
    private boolean multiple(int row) {
        int count = 0;
        for (int n = row * 3; n < row * 3 + 3; n++) if (ready(n)) count++;
        return count > 1;
    }
    private void ring(Element root) {
        int[] occupied = rows();
        if (occupied.length == 0) return;
        int r = radius, x = width / 2, y = height / 2;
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
            ctx.setStrokeStyle(tick % 8 == 0 ? accent : "rgba(203,229,239,.55)"); ctx.stroke();
        }
        double step = Math.PI * 2 / occupied.length;
        for (int k = 0; k < occupied.length; k++) {
            int row = occupied[k];
            boolean over = hover >= 0 && hover / 3 == row;
            int i = over ? hover : Loadout.preferred(data, row);
            double angle = k * step - Math.PI / 2, half = step * .5 - .015;
            double dist = r * .73;
            if (hudTheme == 1) {
                dist = r * .76;
                ctx.beginPath(); ctx.moveTo(r, r); ctx.lineTo(r + Math.cos(angle) * dist, r + Math.sin(angle) * dist);
                ctx.setStrokeStyle(over ? accent : "rgba(172,201,239,.38)"); ctx.setLineWidth(over ? 5 : 2); ctx.stroke();
            } else {
                boolean signal = hudTheme == 2;
                ctx.beginPath();
                ctx.arc(r, r, r * (signal ? .9 : .99), angle - half, angle + half);
                ctx.arc(r, r, r * .47, angle + half, angle - half, true);
                ctx.closePath();
                ctx.setFillStyle(signal ? over ? "rgba(28,172,158,.34)" : "rgba(4,32,38,.23)"
                        : over ? "rgba(184,114,31,.64)" : "rgba(18,27,35,.59)"); ctx.fill();
                if (signal) {
                    ctx.beginPath(); ctx.arc(r, r, r * .94, angle - half, angle + half);
                }
                ctx.setStrokeStyle(over ? accent : "rgba(139,185,198,.54)"); ctx.setLineWidth(over ? 5 : 2); ctx.stroke();
            }
            var tile = box(root, "column sector" + (over ? " live" : ""));
            place(tile, x + Math.cos(angle) * dist, y + Math.sin(angle) * dist, (int)(r * .46), (int)(r * .30));
            if (ready(i)) art(tile, stack(i)); else text(tile, "tag", "不可用");
            text(tile, "index", multiple(row) ? "←  " + address(i) + "  →" : address(i));
        }
        int i = hover < 0 ? current : hover;
        var center = box(root, "column core");
        place(center, x, y, (int)(r * .78), (int)(r * .78));
        var item = stack(i);
        text(center, "value", name(item));
        text(center, "counter", amount(item));
        if (IGun.getIGunOrNull(item) != null) text(center, "tag", reserve(item));
        var line = box(center, "row");
        if (multiple(i / 3)) text(line, "arrows", "←");
        for (int n = i / 3 * 3; n < i / 3 * 3 + 3; n++) if (ready(n)) text(line, n == i ? "value" : "tag", address(n));
        if (multiple(i / 3)) text(line, "arrows", "→");
        pointer = box(root, "pointer");
    }
}

package com.sighs.universalarmory.portable.client;

import com.sighs.apricityui.element.Canvas;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.universalarmory.portable.Loadout;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.resource.pojo.display.gun.AmmoCountStyle;
import com.tacz.guns.resource.pojo.data.gun.Bolt;
import com.tacz.guns.util.AttachmentDataUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import java.util.Arrays;
import static com.sighs.universalarmory.portable.client.PortableClient.*;

final class CombatHud extends KitView {
    private final Element status;
    private Reading previous;
    private record Reading(String amount, int reserve, int level, String mode, String state, int heat, String texture) {}

    CombatHud(Document doc, Element root, boolean visible, boolean gunStatus) {
        super(doc, view);
        if (visible) {
            var bar = box(root, hudTheme == 1 ? "row rail" : "column rail");
            int[] list = rows();
            int at = Arrays.binarySearch(list, current / 3);
            if (quickHudNearbyOnly && list.length >= 3 && at >= 0)
                list = new int[]{list[Math.floorMod(at - 1, list.length)], list[at], list[(at + 1) % list.length]};
            for (int row : list) {
                int slot = row == current / 3 ? current : Loadout.preferred(data, row);
                var cell = box(bar, "row token" + (slot == current ? " live" : ""));
                text(cell, "index", address(slot));
                if (ready(slot)) art(cell, stack(slot)); else text(cell, "alert", "—");
            }
        }
        if (!gunStatus) { status = null; return; }
        var cluster = box(root, "column cluster");
        if (showSpecialHud) {
            var tools = box(cluster, "row tools");
            for (String role : new String[]{"Melee", "Throw"}) {
                int i = Loadout.find(data, role);
                if (i < 0) continue;
                var tile = box(tools, "row auxiliary");
                text(tile, "tag", role.equals("Melee") ? "近战" : "投掷");
                if (ready(i)) { art(tile, stack(i)); text(tile, "", amount(stack(i))); }
                else text(tile, "alert", "—");
            }
        }
        status = box(cluster, "row status");
    }

    private Reading read(ItemStack item) {
        var gun = IGun.getIGunOrNull(item);
        if (gun == null && isGun(item)) {
            var profile = com.sighs.universalarmory.armory.SbwProfile.read(item);
            int capacity = profile.stats().getOrDefault("MAGAZINE", 0d).intValue();
            int count = profile.loaded();
            return new Reading(capacity > 0 ? Integer.toString(count) : "—", profile.ammo().isEmpty() ? -1 : view.getInt("Ammo"),
                    capacity > 0 ? Math.min(100, Math.round(100f * count / capacity)) : 0, "SBW", "", -1, "");
        }
        if (gun == null) return new Reading(amount(item), -1, 0, "", "", -1, "");
        var model = KitView.gun(item).gunData();
        var display = TimelessAPI.getGunDisplay(item).orElse(null);
        var op = IGunOperator.fromLivingEntity(Minecraft.getInstance().player);
        int reserve = view.getInt("Ammo");
        int loaded = gun.getCurrentAmmoCount(item);
        int capacity = model == null ? 0 : AttachmentDataUtils.getAmmoCountWithAttachment(item, model);
        if (model != null && model.getBolt() != Bolt.OPEN_BOLT && gun.hasBulletInBarrel(item)) loaded++;
        boolean direct = gun.useInventoryAmmo(item);
        int count = direct ? reserve : loaded;
        int level = Math.min(100, Math.round(100f * count / Math.max(1, capacity)));
        boolean percent = display != null && display.getAmmoCountStyle() == AmmoCountStyle.PERCENT;
        var icon = display == null ? null : count == 0 && display.getHudEmptyTexture() != null ? display.getHudEmptyTexture() : display.getHUDTexture();
        int heat = model != null && model.hasHeatData() ? Math.round(100f * gun.getHeatAmount(item) / Math.max(.001f, model.getHeatData().getHeatMax())) : -1;
        var bridge = item.getTagElement(com.sighs.universalarmory.armory.TaczPerks.TAG);
        boolean locked = heat >= 0 && gun.isOverheatLocked(item);
        if (heat < 0 && bridge != null && bridge.getCompound("GunData").contains("Heat")) {
            heat = (int)Math.round(bridge.getCompound("GunData").getDouble("Heat"));
            locked = bridge.getCompound("GunData").getBoolean("OverHeat");
        }
        String state = locked ? "过热" : op.getSynReloadState().getStateType().isReloading() ? "装填中" : op.getSynIsBolting() ? "循环中" : count == 0 ? "空" : "";
        return new Reading(percent && !direct ? level + "%" : Integer.toString(count), direct ? -1 : reserve, level,
                switch (gun.getFireMode(item)) {
                    case SEMI -> "单发";
                    case AUTO -> "自动";
                    case BURST -> "点射";
                    default -> "—";
                }, state, heat, icon == null ? "" : icon.toString());
    }

    void update() {
        if (status == null) return;
        var hand = Minecraft.getInstance().player.getMainHandItem();
        var now = read(hand);
        if (now.equals(previous)) return;
        previous = now;
        status.setInnerHTML("");
        if (hudTheme == 2 && !now.mode.isEmpty()) {
            Canvas dial = new Canvas(document);
            dial.setWidth(84); dial.setHeight(84); status.append(dial);
            var ctx = dial.getContext("2d");
            for (int j = 0; j < 24; j++) {
                double start = 2.25 + .205 * j;
                ctx.beginPath(); ctx.arc(42, 42, 35, start, start + .155);
                ctx.setLineWidth(7); ctx.setStrokeStyle(j * 100 < now.level * 24 ? "#54efcf" : "rgba(140,195,200,.38)"); ctx.stroke();
            }
        }
        var title = box(status, "column summary");
        text(title, "cut", name(hand));
        art(title, hand, now.texture);
        var values = box(status, "column values");
        var line = box(values, "row digits");
        text(line, now.level < 20 && !now.mode.isEmpty() ? "counter alert" : "counter", now.amount);
        if (now.reserve >= 0) text(line, "reserve", "/ " + now.reserve);
        if (!now.mode.isEmpty()) {
            var modes = box(values, "row");
            text(modes, "value", now.mode);
            text(modes, "alert", now.state);
            if (hudTheme != 2) box(box(values, "gauge"), "charge").setAttribute("style", "width:" + now.level + "%");
            if (now.heat >= 0) {
                text(values, "alert", "热量  " + now.heat + "%");
                box(box(values, "gauge"), "warm").setAttribute("style", "width:" + Math.min(100,now.heat) + "%");
            }
        }
    }
}

package com.sighs.universalarmory.portable.client;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.universalarmory.apricity.element.GunShowElement;
import com.sighs.universalarmory.armory.ArmoryEntry;
import com.sighs.universalarmory.armory.ArmoryItemIdentity;
import com.sighs.universalarmory.portable.Loadout;
import com.sighs.universalarmory.util.PlainText;
import com.tacz.guns.api.item.IGun;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.math.BigInteger;
import java.util.List;
import java.util.Locale;

class KitView {
    final Document document;
    final CompoundTag data;

    KitView(Document document, CompoundTag data) {
        this.document = document;
        this.data = data;
    }

    Element add(Element parent, String tag, String style, String content) {
        Element element = Element.init(document.createElement(tag));
        element.setAttribute("class", style);
        if (!content.isEmpty()) element.setTextContent(content);
        parent.append(element);
        return element;
    }
    Element box(Element parent, String style) { return add(parent, "div", style, ""); }
    Element text(Element parent, String style, String content) { return add(parent, "span", style, content); }
    static boolean isGun(ItemStack stack) { return ArmoryItemIdentity.kind(stack) == ArmoryItemIdentity.Kind.GUN; }
    static String name(ItemStack stack) {
        return isGun(stack) ? gun(stack).name() : PlainText.strip(stack.getHoverName().getString());
    }
    static String address(int i) { return (i / 3 + 1) + "" + (char) ('A' + i % 3); }
    static String label(String type) {
        if (type != null && type.startsWith("SBW:"))
            return com.sighs.universalarmory.armory.SbwLabels.gunType(type.substring(4));
        return switch (type.toLowerCase(Locale.ROOT)) {
            case "rifle" -> "突击步枪";
            case "smg" -> "冲锋枪";
            case "mg" -> "机枪";
            case "sniper" -> "狙击步枪";
            case "dmr" -> "精确射手步枪";
            case "pistol" -> "手枪";
            case "shotgun" -> "霰弹枪";
            case "rpg" -> "发射器";
            case "scope" -> "瞄具";
            case "muzzle" -> "枪口";
            case "barrel" -> "枪管";
            case "grip" -> "握把";
            case "stock" -> "枪托";
            case "laser" -> "激光";
            case "extended_mag" -> "弹匣";
            default -> type;
        };
    }
    static ArmoryEntry gun(ItemStack stack) {
        return new ArmoryEntry(ArmoryItemIdentity.key(stack), stack, BigInteger.ONE, List.of(), ArmoryEntry.Origin.INVENTORY, -1);
    }
    void parts(Element parent, ArmoryEntry entry) {
        var badge = box(parent, "row fittings");
        badge.setAttribute("title", "已装配件");
        badge.setInnerHTML("<svg width='18' height='18' viewBox='0 0 24 24'><path fill='#91c6de' d='M2 3H11V7H22V10H11V14H2Z M2 17H13V13H22V22H13V20H2Z'/></svg>");
        text(badge, "value", String.valueOf(entry.attachmentCount()));
    }
    String reserve(ItemStack item) {
        var type = com.sighs.universalarmory.portable.ArmoryAmmoSource.type(item);
        return type == null || !data.getCompound("Reserves").contains(type.toString()) ? "备弹 —" : "备弹 " + data.getCompound("Reserves").getInt(type.toString());
    }
    static String amount(ItemStack stack) {
        if (ArmoryItemIdentity.isSuperbWarfareGun(stack)) {
            var profile = com.sighs.universalarmory.armory.SbwProfile.read(stack);
            return profile.stats().isEmpty() ? "—" : String.valueOf(profile.loaded());
        }
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun != null) return String.valueOf(gun.getCurrentAmmoCount(stack) + (gun.hasBulletInBarrel(stack) ? 1 : 0));
        return stack.isDamageableItem() ? "耐久 " + (stack.getMaxDamage() - stack.getDamageValue()) + "/" + stack.getMaxDamage() : "×" + stack.getCount();
    }
    Element art(Element parent, ItemStack stack) {
        return art(parent, stack, "");
    }
    Element art(Element parent, ItemStack stack, String texture) {
        Element image;
        if (isGun(stack)) {
            image = GunShowElement.icon(document, stack, texture);
            image.setAttribute("class", "profile");
        } else {
            image = new com.sighs.apricityui.element.Item(document);
            image.setTextContent(stack.copyWithCount(1).save(new CompoundTag()).toString());
            image.setAttribute("class", "sprite");
        }
        parent.append(image);
        return image;
    }
    void insignia(Element parent) {
        var mark = box(parent, "row mark");
        for (int i = 0; i < 3; i++) box(mark, "blade blade" + i);
    }
    Element platform(Element parent) {
        var stage = box(parent, "stage");
        var reticle = box(stage, "reticle");
        for (int i = 0; i < 4; i++) box(reticle, "corner corner" + i);
        return stage;
    }
    String badges(int i) {
        String tags = address(i);
        if (Loadout.preferred(data, i / 3) == i) tags += "  首选";
        if (Loadout.find(data, "Melee") == i) tags += "  " + PortableClient.label(2);
        if (Loadout.find(data, "Throw") == i) tags += "  " + PortableClient.label(3);
        return tags;
    }
    ItemStack stack(int i) { return ItemStack.of(Loadout.cell(data, i).getCompound("Item")); }
}

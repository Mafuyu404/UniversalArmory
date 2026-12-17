package com.sighs.universalarmory.portable;

import com.sighs.universalarmory.armory.*;
import com.tacz.guns.api.item.IGun;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

final class PortableInventory {
    private PortableInventory() { }

    private static boolean matchesFilter(String filter, ArmoryEntry entry) {
        if (filter.isEmpty()) return true;
        if (filter.startsWith("GUN:")) return entry.kind() == ArmoryItemIdentity.Kind.GUN && filter.substring(4).equals(entry.type());
        return entry.kind().name().equals(filter);
    }

    static void page(ServerPlayer player, ArmoryStorage storage, CompoundTag req, CompoundTag view, String focus) {
        String filter = req.getString("Filter");
        String search = req.getString("Search").toLowerCase(Locale.ROOT);
        if (search.length() > 128) throw new IllegalArgumentException("搜索内容过长");
        List<ArmoryEntry> rows = new ArrayList<>();
        Map<String, Integer> gunTypes = new java.util.TreeMap<>();
        for (var entry : storage.entries()) {
            var stack = entry.prototype();
            var armoryEntry = new ArmoryEntry(ArmoryItemIdentity.key(stack), stack, entry.quantity(), List.of(entry.id()), ArmoryEntry.Origin.INVENTORY, -1);
            rows.add(armoryEntry);
            if (armoryEntry.kind() == ArmoryItemIdentity.Kind.GUN)
                gunTypes.merge(armoryEntry.type(), 1, Integer::sum);
        }
        for (var unlock : storage.attachmentUnlocks().entrySet()) {
            var item = ArmoryAttachmentPool.stack(unlock.getKey());
            if (!item.isEmpty()) rows.add(new ArmoryEntry(unlock.getKey(), item, unlock.getValue(), List.of(), ArmoryEntry.Origin.INVENTORY, -1));
        }
        var categories = new CompoundTag();
        gunTypes.forEach(categories::putInt);
        view.put("GunTypes", categories);
        rows.removeIf(entry -> !matchesFilter(filter, entry) || !search.isEmpty()
                && !(entry.name() + " " + entry.type() + " " + ArmoryItemIdentity.resourceId(entry.stack()) + " " + entry.key()).toLowerCase(Locale.ROOT).contains(search));
        if (req.getBoolean("Sort")) rows.sort(Comparator.comparing(ArmoryEntry::quantity).reversed());
        int pages = Math.max(1, (rows.size() + 11) / 12);
        int page = Math.max(0, Math.min(pages - 1, req.getInt("Page")));
        view.putInt("Page", page);
        view.putInt("Pages", pages);
        var list = new ListTag();
        for (var entry : rows.subList(page * 12, Math.min(page * 12 + 12, rows.size()))) {
            var row = new CompoundTag();
            String id = entry.inventoryIds().isEmpty() ? "" : entry.inventoryIds().get(0);
            row.putString("Id", id);
            row.putString("Quantity", entry.quantity().toString());
            ArmoryAmmoSource.describe(view, storage, entry.stack());
            row.putBoolean("Busy", storage.busy(id));
            row.put("Item", entry.stack().save(new CompoundTag()));
            list.add(row);
        }
        view.put("Entries", list);
        var gun = storage.prototype(focus);
        if (ArmoryItemIdentity.kind(gun) != ArmoryItemIdentity.Kind.GUN) return;
        if (ArmoryItemIdentity.isSuperbWarfareGun(gun)) SbwPerks.counts(view, storage, List.of());
        view.putString("Focus", focus);
        view.put("Gun", gun.save(new CompoundTag()));
        view.putBoolean("Busy", storage.busy(focus));
        ArmoryAmmoSource.describe(view, storage, gun);
        var type = ArmoryAmmoSource.type(gun);
        view.putInt("Ammo", type == null ? 0 : view.getCompound("Reserves").getInt(type.toString()));
        if (IGun.getIGunOrNull(gun) == null) return;
        var options = ArmoryAttachmentPool.serialize(ArmoryAttachmentPool.options(player, () -> storage, gun, focus,
                new ArmoryTransaction(player, null, storage), false));
        for (Tag value : options) {
            CompoundTag option = (CompoundTag) value;
            option.remove("Recipe");
            option.remove("Craftable");
            option.remove("Reason");
            option.getList("Sources", Tag.TAG_COMPOUND).removeIf(source -> {
                String location = ((CompoundTag) source).getString("Location");
                return location.startsWith("armory:") && storage.busy(location.substring(7));
            });
        }
        view.put("Options", options);
    }
}

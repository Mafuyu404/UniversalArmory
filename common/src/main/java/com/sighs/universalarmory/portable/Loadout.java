package com.sighs.universalarmory.portable;

import com.sighs.universalarmory.armory.ArmoryItemIdentity;
import com.sighs.universalarmory.armory.ArmoryStorage;
import com.tacz.guns.api.item.IGun;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

public final class Loadout {
    public static final int SIZE = 27;
    private Loadout() { }

    public static CompoundTag cell(CompoundTag data, int index) { return data.getCompound("C" + index); }
    public static boolean valid(int index) { return index >= 0 && index < SIZE; }
    public static int find(CompoundTag data, String field) {
        String uid = data.getString(field);
        if (!uid.isEmpty()) for (int i = 0; i < SIZE; i++) if (uid.equals(cell(data, i).getString("Uid"))) return i;
        return -1;
    }
    public static int preferred(CompoundTag data, int row) {
        int i = find(data, "P" + row);
        return i >= 0 && i / 3 == row ? i : row * 3;
    }
    public static int rows(CompoundTag data) {
        int last = -1;
        boolean gap = false;
        for (int r = 0; r < 9; r++) {
            if (!cell(data, r * 3).isEmpty()) last = r;
        }
        for (int r = 0; r < last; r++) gap |= cell(data, r * 3).isEmpty();
        return Math.max(3, Math.min(9, last + (gap ? 1 : 2)));
    }
    public static boolean bagSlot(int slot) { return slot >= 0 && slot < 36 || slot == 40; }
    public static boolean ordinary(ItemStack item) {
        return !item.isEmpty() && !(item.getItem() instanceof PortableItem) && ArmoryItemIdentity.kind(item) == ArmoryItemIdentity.Kind.OTHER;
    }
    public static String fingerprint(ItemStack item) {
        String key = IGun.getIGunOrNull(item) == null ? ArmoryItemIdentity.key(item)
                : com.sighs.universalarmory.template.GunConfigurationKey.of(item);
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
    }
    static int locate(ServerPlayer player, CompoundTag ref) {
        int slot = ref.getInt("Slot");
        String key = ref.getString("Key");
        var inventory = player.getInventory();
        if (bagSlot(slot) && key.equals(fingerprint(inventory.getItem(slot)))) return slot;
        int found = -1;
        for (int i = 0; i <= 40; i++) {
            if (!bagSlot(i) || inventory.getItem(i).isEmpty() || !key.equals(fingerprint(inventory.getItem(i)))) continue;
            if (found >= 0) return -1;
            found = i;
        }
        if (found >= 0) {
            ref.putInt("Slot", found);
            PortableData.get(player).setDirty();
        }
        return found;
    }
    static ItemStack resolve(ServerPlayer player, CompoundTag data, ArmoryStorage storage, int index) {
        var ref = cell(data, index);
        if (ref.isEmpty()) return ItemStack.EMPTY;
        if (ref.contains("Slot")) {
            int slot = locate(player, ref);
            return slot < 0 ? ItemStack.EMPTY : player.getInventory().getItem(slot);
        }
        String id = ref.getString("Id");
        if (storage == null || !data.getString("Link").equals(ref.getString("Link")) || !storage.available(id, player.getUUID())) return ItemStack.EMPTY;
        ItemStack stack = storage.prototype(id);
        return !stack.isEmpty() && ref.getString("Key").equals(fingerprint(stack)) ? stack : ItemStack.EMPTY;
    }
    public static void remapCarried(ServerPlayer player, UUID link, String oldId, String newId, ItemStack item) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            var device = inventory.getItem(i);
            if (!(device.getItem() instanceof PortableItem)) continue;
            var saved = PortableData.get(player);
            var profile = saved.profile(player, device, false);
            if (profile == null || !link.toString().equals(profile.getString("Link"))) continue;
            remap(profile, oldId, newId, item);
            saved.setDirty();
        }
    }
    static void remap(CompoundTag data, String oldId, String newId, ItemStack item) {
        for (int i = 0; i < SIZE; i++) {
            var ref = cell(data, i);
            if (oldId.equals(ref.getString("Id")) && data.getString("Link").equals(ref.getString("Link"))) {
                ref.putString("Id", newId);
                ref.putString("Key", fingerprint(item));
            }
        }
    }
    static void edit(ServerPlayer player, CompoundTag data, ArmoryStorage storage, CompoundTag req) {
        int i = req.getInt("Index");
        if (!valid(i)) throw new IllegalArgumentException("无效槽位");
        CompoundTag ref = cell(data, i);
        String action = req.getString("Action");
        if (action.equals("assign")) {
            CompoundTag next = new CompoundTag();
            next.putString("Uid", UUID.randomUUID().toString());
            String id = req.getString("Id");
            ItemStack stack;
            if (!id.isEmpty()) {
                if (storage == null || storage.busy(id)) throw new IllegalArgumentException("库存枪械不可用");
                stack = storage.prototype(id);
                if (ArmoryItemIdentity.kind(stack) != ArmoryItemIdentity.Kind.GUN) throw new IllegalArgumentException("库存枪械不可用");
                next.putString("Id", id);
                next.putString("Link", data.getString("Link"));
            } else {
                int slot = req.getInt("Slot");
                if (!bagSlot(slot) || !ordinary(stack = player.getInventory().getItem(slot))) throw new IllegalArgumentException("背包来源无效");
                next.putInt("Slot", slot);
            }
            String key = fingerprint(stack);
            if (!key.equals(req.getString("Key"))) throw new IllegalArgumentException("来源已变，请重选");
            next.putString("Key", key);
            data.put("C" + i, next);
        } else {
            if (ref.isEmpty()) throw new IllegalArgumentException("空槽位");
            switch (action) {
                case "clear" -> data.remove("C" + i);
                case "move" -> {
                    int to = req.getInt("To");
                    if (!valid(to)) throw new IllegalArgumentException("目标无效");
                    data.put("C" + i, cell(data, to));
                    data.put("C" + to, ref);
                }
                case "prefer" -> data.putString("P" + i / 3, ref.getString("Uid"));
                case "Melee", "Throw" -> {
                    if (find(data, action) == i) data.remove(action);
                    else data.putString(action, ref.getString("Uid"));
                }
                default -> throw new IllegalArgumentException("未知编辑操作");
            }
        }
        for (int row = 0; row < 9; row++) {
            int dest = row * 3;
            for (int src = dest; src < row * 3 + 3; src++) {
                var entry = cell(data, src);
                data.remove("C" + src);
                if (!entry.isEmpty()) data.put("C" + dest++, entry);
            }
            data.putString("P" + row, cell(data, preferred(data, row)).getString("Uid"));
        }
        for (String field : new String[]{"Melee", "Throw"}) if (find(data, field) < 0) data.remove(field);
    }

    static boolean supported(ItemStack item) {
        IGun gun = IGun.getIGunOrNull(item);
        return !item.isEmpty() && !(item.getItem() instanceof ProjectileWeaponItem) && (gun == null || ArmoryAmmoSource.type(item) != null);
    }

    static CompoundTag snapshot(ServerPlayer player, CompoundTag data, ArmoryStorage storage) {
        var view = data.copy();
        view.remove("Owner");
        view.putBoolean("Online", storage != null);
        for (int i = 0; i < SIZE; i++) {
            var ref = cell(view, i);
            if (ref.isEmpty()) continue;
            ItemStack item = resolve(player, data, storage, i);
            if (ref.contains("Slot")) ref.putInt("Slot", cell(data, i).getInt("Slot"));
            ref.putBoolean("Ready", supported(item));
            ArmoryAmmoSource.describe(view, storage, item);
            if (!item.isEmpty()) ref.put("Item", item.save(new CompoundTag()));
        }
        return view;
    }
}

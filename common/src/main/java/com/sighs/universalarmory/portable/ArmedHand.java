package com.sighs.universalarmory.portable;

import com.sighs.universalarmory.armory.ArmoryNetwork;
import com.sighs.universalarmory.armory.ArmoryStorage;
import com.tacz.guns.api.entity.IGunOperator;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class ArmedHand {
    private static final Map<Player, ArmedHand> HANDS = new ConcurrentHashMap<>();
    private final CompoundTag data;
    private final ArmoryStorage storage;
    private final String session;
    private int index = -1, previous = -1, restore = -1, deadline, sequence, slot = -1, ammo;
    private String lease = "", reserved = "", quick = "";
    private ItemStack item = ItemStack.EMPTY, last = ItemStack.EMPTY;
    private long revision = -1;

    private ArmedHand(CompoundTag data, ArmoryStorage storage, String session) {
        this.data = data;
        this.storage = storage;
        this.session = session;
    }

    public static boolean active(LivingEntity player) { return HANDS.containsKey(player); }
    public static ItemStack get(Player player) {
        var hand = HANDS.get(player);
        if (hand == null) return null;
        return hand.slot < 0 ? hand.item : player.getInventory().getItem(hand.slot);
    }
    public static boolean set(Player player, ItemStack next) {
        var hand = HANDS.get(player);
        if (hand == null) return false;
        if (hand.slot >= 0) {
            player.getInventory().setItem(hand.slot, next);
            player.getInventory().setChanged();
        }
        return true;
    }
    public static int ammo(LivingEntity player, int count, boolean consume) {
        var hand = HANDS.get(player);
        if (hand == null) return 0;
        if (hand.storage == null) return Math.min(count, hand.ammo);
        return ArmoryAmmoSource.take(hand.storage, ArmoryAmmoSource.type(hand.item), count, consume);
    }
    public static void client(Player player, CompoundTag view) {
        if (view == null) { HANDS.remove(player); return; }
        var hand = HANDS.computeIfAbsent(player, p -> new ArmedHand(view, null, view.getString("Session")));
        hand.slot = view.getInt("Slot");
        ItemStack next = ItemStack.of(view.getCompound("Hand"));
        if (hand.index != view.getInt("Current") || !ItemStack.matches(next, hand.item)) hand.item = next;
        hand.index = view.getInt("Current");
        hand.ammo = view.getInt("Ammo");
    }

    static void enter(ServerPlayer player, CompoundTag data, ArmoryStorage storage) {
        var hand = new ArmedHand(data, storage, UUID.randomUUID().toString());
        if (player.isUsingItem() || !hand.fallback(player)) throw new IllegalArgumentException("没有可用槽位或正在使用物品");
        HANDS.put(player, hand);
        hand.sync(player);
    }

    private boolean fallback(ServerPlayer player) {
        int first = Loadout.find(data, "Last");
        if (first >= 0 && select(player, first, false)) return true;
        for (int row = 0; row < 9; row++) {
            int start = Loadout.preferred(data, row);
            for (int n = 0; n < 3; n++) if (select(player, row * 3 + (start + n) % 3, false)) return true;
        }
        return false;
    }

    private boolean select(ServerPlayer player, int target, boolean temporary) {
        if (!Loadout.valid(target)) return false;
        ItemStack stack = Loadout.resolve(player, data, storage, target);
        if (!Loadout.supported(stack)) return false;
        var ref = Loadout.cell(data, target);
        String next = "";
        if (ref.contains("Id")) {
            String id = ref.getString("Id");
            next = storage.acquire(id, player.getUUID());
            if (!next.equals(id)) Loadout.remap(data, id, next, stack);
            stack = storage.inUse(next, player.getUUID());
        }
        if (!lease.isEmpty() && !lease.equals(next) && !reserved.equals(lease)) storage.release(lease, player.getUUID());
        lease = next;
        slot = ref.contains("Slot") ? ref.getInt("Slot") : -1;
        index = target;
        item = stack;
        last = stack.copy();
        if (!temporary) {
            data.putString("P" + target / 3, ref.getString("Uid"));
            data.putString("Last", ref.getString("Uid"));
        }
        PortableData.get(player).setDirty();
        return true;
    }

    static void request(ServerPlayer player, CompoundTag req) {
        var hand = HANDS.get(player);
        if (!hand.session.equals(req.getString("Session")) || hand.sequence >= req.getInt("Sequence")) return;
        hand.sequence = req.getInt("Sequence");
        String action = req.getString("Action");
        if (hand.restore >= 0) {
            if (action.equals("finish")) {
                if (hand.quick.equals("Melee") && !hand.lease.isEmpty()
                        && IGunOperator.fromLivingEntity(player).getDataHolder().meleePrepTickCount >= 0) return;
                hand.finish(player);
            }
            return;
        }
        if (player.isUsingItem()) throw new IllegalArgumentException("正在使用物品");
        boolean temporary = action.equals("Melee") || action.equals("Throw");
        int target = switch (action) {
            case "select" -> req.getInt("Index");
            case "previous" -> hand.previous;
            case "Melee", "Throw" -> Loadout.find(hand.data, action);
            default -> -1;
        };
        int old = hand.index;
        if (temporary) hand.reserved = hand.lease;
        if (!hand.select(player, target, temporary)) {
            hand.reserved = "";
            throw new IllegalArgumentException("槽位不可用或未设置");
        }
        if (temporary) {
            hand.restore = old;
            hand.quick = action;
            hand.deadline = player.tickCount + 400;
        } else if (target != old) hand.previous = old;
        hand.sync(player);
    }

    private void finish(ServerPlayer player) {
        int target = restore;
        restore = -1;
        quick = "";
        String held = reserved;
        reserved = "";
        if (player.isUsingItem()) player.stopUsingItem();
        if (!select(player, target, false)) {
            storage.release(held, player.getUUID());
            if (!fallback(player)) { exit(player); return; }
        }
        sync(player);
    }

    private void sync(ServerPlayer player) {
        CompoundTag view = Loadout.snapshot(player, data, storage);
        view.putString("Session", session);
        view.putInt("Current", index);
        view.putInt("Previous", previous);
        view.putInt("Slot", slot);
        view.putString("Quick", quick);
        view.put("Hand", item.save(new CompoundTag()));
        view.putInt("Ammo", ammo(player, Integer.MAX_VALUE, false));
        revision = storage.revision();
        ArmoryNetwork.portable(player, view);
    }

    static void tick(ServerPlayer player) {
        var hand = HANDS.get(player);
        ItemStack now = get(player);
        if (hand.slot < 0 && com.sighs.universalarmory.armory.ArmoryItemIdentity.isSuperbWarfareGun(now)) {
            now.inventoryTick(player.level(), player, player.getInventory().selected, true);
        }
        boolean changed = !ItemStack.matches(hand.last, now);
        if (changed) {
            if (hand.slot == -1) {
                hand.storage.dirty();
                Loadout.remap(hand.data, hand.lease, hand.lease, now);
            } else if (!now.isEmpty() && now.getItem() == hand.last.getItem() && now == hand.item) {
                for (int i = 0; i < Loadout.SIZE; i++) {
                    var ref = Loadout.cell(hand.data, i);
                    if (ref.contains("Slot") && ref.getInt("Slot") == hand.slot && ref.getString("Key").equals(Loadout.fingerprint(hand.last))) {
                        ref.putString("Key", Loadout.fingerprint(now));
                    }
                }
            }
            PortableData.get(player).setDirty();
            hand.last = now.copy();
        }
        if (hand.restore >= 0 && player.tickCount >= hand.deadline) { hand.finish(player); return; }
        if (now.isEmpty() || hand.slot >= 0 && now != hand.item) {
            if (hand.restore >= 0) hand.finish(player);
            else if (hand.fallback(player)) hand.sync(player);
            else exit(player);
            return;
        }
        if (changed || hand.revision != hand.storage.revision() || player.tickCount % 40 == 0) hand.sync(player);
    }

    public static void exit(ServerPlayer player) {
        var hand = HANDS.get(player);
        if (hand == null) return;
        if (player.isUsingItem()) player.stopUsingItem();
        IGunOperator.fromLivingEntity(player).cancelReload();
        HANDS.remove(player);
        hand.storage.release(hand.lease, player.getUUID());
        hand.storage.release(hand.reserved, player.getUUID());
        var end = new CompoundTag();
        end.putBoolean("Exit", true);
        ArmoryNetwork.portable(player, end);
    }
}

package com.sighs.universalarmory.portable;

import com.sighs.universalarmory.armory.*;
import com.sighs.universalarmory.block.entity.ArmoryBlockEntity;
import com.tacz.guns.api.item.IGun;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.*;

public final class PortableService {
    private static final Map<ServerPlayer, PortableService> PLAYERS = new IdentityHashMap<>();
    private final ServerPlayer player;
    private final Map<Integer, ItemStack> exempt = new HashMap<>();
    private CompoundTag data;
    private ItemStack device = ItemStack.EMPTY;
    private ArmoryStorage storage;
    private BlockPos pairing;
    private String token = "";
    private int sequence, lastTick, calls;
    private boolean editing;
    private long seen;

    private PortableService(ServerPlayer player) { this.player = player; }

    private static PortableService of(ServerPlayer player) {
        return PLAYERS.computeIfAbsent(player, PortableService::new);
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new IllegalArgumentException(reason);
    }

    private boolean eligible() {
        return player.isAlive() && !player.isSpectator() && player.containerMenu == player.inventoryMenu;
    }

    private void use(ItemStack stack, CompoundTag profile) {
        if (data != profile) exempt.clear();
        data = profile;
        device = stack;
        storage = data.contains("Link") ? ArmorySavedData.get(player.serverLevel()).findExisting(UUID.fromString(data.getString("Link"))) : null;
    }

    private boolean carried() {
        if (data == null) return false;
        for (int i = 0; i <= 40; i++) {
            if (!Loadout.bagSlot(i)) continue;
            var item = player.getInventory().getItem(i);
            if (item.getItem() instanceof PortableItem && PortableData.get(player).profile(player, item, false) == data) {
                device = item;
                return true;
            }
        }
        return false;
    }

    private boolean choose() {
        var inventory = player.getInventory();
        for (int i = -3; i < 36; i++) {
            if (i == -1) {
                if (carried() && storage != null) return true;
                continue;
            }
            ItemStack item = inventory.getItem(i == -3 ? inventory.selected : i == -2 ? 40 : i);
            if (!(item.getItem() instanceof PortableItem)) continue;
            CompoundTag profile = PortableData.get(player).profile(player, item, false);
            if (profile == null || !profile.contains("Link")) continue;
            use(item, profile);
            if (storage != null) return true;
        }
        return false;
    }

    public static void open(ServerPlayer player, ItemStack item, ArmoryBlockEntity target) {
        var service = of(player);
        if (!service.eligible() || ArmedHand.active(player)) return;
        CompoundTag profile = PortableData.get(player).profile(player, item, true);
        if (profile == null) return;
        service.use(item, profile);
        service.token = UUID.randomUUID().toString();
        service.sequence = 0;
        service.editing = true;
        service.pairing = null;
        if (target != null) {
            if (!service.reachable(target.getBlockPos())) return;
            if (!profile.contains("Link") || profile.getString("Link").equals(target.inventoryId().toString())) {
                service.bind(target);
            } else service.pairing = target.getBlockPos().immutable();
        }
        var initial = new CompoundTag();
        initial.putString("Filter", "GUN");
        service.respond(initial, true, "");
    }

    private boolean reachable(BlockPos pos) {
        return player.serverLevel().hasChunkAt(pos) && player.distanceToSqr(pos.getX()+0.5, pos.getY()+0.5, pos.getZ()+0.5) <= 36
                && player.serverLevel().mayInteract(player, pos) && (player.getMainHandItem() == device || player.getOffhandItem() == device);
    }

    private void bind(ArmoryBlockEntity target) {
        storage = target.storage();
        data.putString("Link", target.inventoryId().toString());
        data.putString("Dimension", player.level().dimension().location().toString());
        data.putLong("Position", target.getBlockPos().asLong());
        pairing = null;
        changed();
    }

    private void changed() {
        data.putLong("Revision", data.getLong("Revision") + 1);
        PortableData.get(player).setDirty();
        var tag = device.getOrCreateTag();
        if (data.contains("Link")) tag.putString("Link", data.getString("Link").substring(0, 8));
        else tag.remove("Link");
        int count = 0;
        for (int r = 0; r < 9; r++) if (!Loadout.cell(data, r * 3).isEmpty()) count++;
        tag.putInt("Rows", count);
        player.getInventory().setChanged();
    }

    public static void handle(ServerPlayer player, CompoundTag req) {
        PortableService service = of(player);
        try {
            service.request(req);
        } catch (IllegalArgumentException | IllegalStateException error) {
            player.displayClientMessage(Component.literal(Objects.toString(error.getMessage(), "操作失败")), true);
            CompoundTag reply = new CompoundTag();
            reply.putString("Error", Objects.toString(error.getMessage(), "操作失败"));
            reply.putString("Token", service.token);
            ArmoryNetwork.portable(player, reply);
        }
    }

    private void request(CompoundTag req) {
        String action = req.getString("Action");
        if (action.equals("exit")) { ArmedHand.exit(player); return; }
        if (lastTick != player.tickCount) { lastTick = player.tickCount; calls = 0; }
        check(++calls <= 12 && eligible(), "当前无法操作");
        if (action.equals("enter")) {
            check(!ArmedHand.active(player) && choose(), "请携带已连接的便携武装");
            editing = false;
            ArmedHand.enter(player, data, storage);
            return;
        }
        if (ArmedHand.active(player)) {
            check(carried(), "设备已断开");
            ArmedHand.request(player, req);
            return;
        }
        check(editing && token.equals(req.getString("Token")) && carried(), "请重新打开便携武装");
        check(req.getInt("Sequence") > sequence, "操作已过期");
        sequence = req.getInt("Sequence");
        if (action.equals("close")) { editing = false; pairing = null; return; }
        if (!action.equals("page")) check(req.getLong("Revision") == data.getLong("Revision"), "配置已变化，请刷新");
        String id = req.getString("Id");
        String focus = req.getString("Focus");
        switch (action) {
            case "page" -> { }
            case "bind" -> {
                check(pairing != null && reachable(pairing) && player.level().getBlockEntity(pairing) instanceof ArmoryBlockEntity, "请重新连接");
                ArmoryBlockEntity target = (ArmoryBlockEntity) player.level().getBlockEntity(pairing);
                check(target.inventoryId().toString().equals(req.getString("Target")), "目标已变化");
                bind(target);
                focus = "";
            }
            case "unbind" -> {
                data.remove("Link");
                storage = null;
                pairing = null;
                changed();
                focus = "";
            }
            case "settings" -> { data.putInt("Auto", req.getInt("Auto") & 7); changed(); }
            case "assign", "move", "clear", "Melee", "Throw", "prefer" -> {
                Loadout.edit(player, data, storage, req);
                changed();
            }
            case "deposit", "withdraw" -> {
                check(storage != null && storage.revision() == req.getLong("Inventory"), "库存已变化，请刷新");
                transfer(req);
            }
            case "install", "uninstall", "apply-code", "reload" -> {
                check(storage != null && storage.revision() == req.getLong("Inventory") && id.equals(focus), "库存已变化，请刷新");
                var result = ArmoryEquipmentService.portable(player, storage, action, id, req.getCompound("Operation"));
                focus = result.inventoryId();
                Loadout.remap(data, id, focus, result.stack());
                changed();
            }
            default -> throw new IllegalArgumentException("不支持的便携操作");
        }
        respond(req, false, focus);
    }

    private void transfer(CompoundTag req) {
        var tx = new ArmoryTransaction(player, null, storage);
        int amount = Math.max(1, req.getInt("Amount"));
        if (req.getString("Action").equals("deposit")) {
            int slot = req.getInt("Slot");
            ItemStack source = tx.inventory(slot);
            check(Loadout.bagSlot(slot) && !source.isEmpty() && !(source.getItem() instanceof PortableItem)
                    && Loadout.fingerprint(source).equals(req.getString("Key")), "背包来源已变化");
            tx.storage().deposit(source.split(amount));
            tx.setInventory(slot, source);
            tx.commit();
        } else {
            String id = req.getString("Id");
            var slots = new ArrayList<>(tx.inventorySnapshot().subList(0, 36));
            ItemStack taken = tx.storage().withdraw(id, amount);
            int count = taken.getCount();
            ArmoryInventoryInsertion.insert(slots, taken, player.getInventory().getMaxStackSize());
            check(count > taken.getCount(), "物品不可取出或背包已满");
            if (!taken.isEmpty()) tx.storage().deposit(taken);
            List<Integer> placed = new ArrayList<>();
            for (int i = 0; i < 36; i++) if (!ItemStack.matches(slots.get(i), tx.inventory(i))) {
                placed.add(i);
                tx.setInventory(i, slots.get(i));
            }
            tx.commit();
            placed.forEach(i -> exempt.put(i, player.getInventory().getItem(i)));
        }
    }

    private void respond(CompoundTag req, boolean open, String focus) {
        var view = Loadout.snapshot(player, data, storage);
        view.putString("Token", token);
        view.putBoolean("Open", open);
        view.putInt("Sequence", sequence);
        if (pairing != null && player.level().getBlockEntity(pairing) instanceof ArmoryBlockEntity target) view.putString("Target", target.inventoryId().toString());
        if (storage != null) {
            view.putLong("Inventory", storage.revision());
            PortableInventory.page(player, storage, req, view, focus);
        }
        ArmoryNetwork.portable(player, view);
    }

    private void collect() {
        int mask = data.getInt("Auto");
        if (mask == 0) return;
        var inventory = player.getInventory();
        ArmoryTransaction tx = null;
        for (int i = 0; i < 36; i++) {
            ItemStack item = inventory.getItem(i);
            if (exempt.get(i) == item) continue;
            exempt.remove(i);
            if (item.isEmpty() || i == inventory.selected || item == player.getUseItem() || item == player.getMainHandItem()) continue;
            int bit = switch (ArmoryItemIdentity.kind(item)) {
                case AMMO -> 1;
                case GUN -> 2;
                case ATTACHMENT, PERK -> 4;
                default -> 0;
            };
            if ((bit & mask) == 0) continue;
            if (tx == null) tx = new ArmoryTransaction(player, null, storage);
            tx.storage().deposit(item);
            tx.setInventory(i, ItemStack.EMPTY);
        }
        if (tx != null) tx.commit();
    }

    public static void tick(ServerPlayer player) {
        var service = of(player);
        boolean active = ArmedHand.active(player);
        if (!service.eligible() || (active || service.editing) && !service.carried()) {
            if (active) ArmedHand.exit(player);
            service.editing = false;
            return;
        }
        if (active) ArmedHand.tick(player);
        if (player.tickCount % 10 != 0) return;
        if (!service.editing && (active || service.choose())) service.collect();
        if (service.storage != null && service.seen != service.storage.revision()) {
            service.seen = service.storage.revision();
            BlockPos pos = BlockPos.of(service.data.getLong("Position"));
            for (var level : player.server.getAllLevels()) {
                if (level.dimension().location().toString().equals(service.data.getString("Dimension")) && level.hasChunkAt(pos)
                        && level.getBlockEntity(pos) instanceof ArmoryBlockEntity target && target.storage() == service.storage) {
                    level.updateNeighbourForOutputSignal(pos, target.getBlockState().getBlock());
                }
            }
        }
    }

    public static void remove(ServerPlayer player) {
        ArmedHand.exit(player);
        PLAYERS.remove(player);
    }
}

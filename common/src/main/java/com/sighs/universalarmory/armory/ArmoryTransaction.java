package com.sighs.universalarmory.armory;

import com.sighs.universalarmory.block.entity.ArmoryBlockEntity;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

public final class ArmoryTransaction {
    private final ServerPlayer player;
    private final ArmoryBlockEntity armory;
    private final ListTag originalStorage;
    private final List<ItemStack> originalInventory = new ArrayList<>();
    private final List<ItemStack> inventory = new ArrayList<>();
    private final ArmoryStorage draft = new ArmoryStorage(() -> { });
    private boolean committed;

    private final ArmoryStorage actual;
    private final long revision;

    public ArmoryTransaction(ServerPlayer player, ArmoryBlockEntity armory) {
        this(player, armory, armory.storage());
    }

    public ArmoryTransaction(ServerPlayer player, ArmoryBlockEntity armory, ArmoryStorage actual) {
        this.player = player;
        this.armory = armory;
        this.actual = actual;
        revision = actual.revision();
        originalStorage = actual.save();
        draft.load(originalStorage);
        draft.copyLeases(actual);
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            originalInventory.add(stack.copy());
            inventory.add(stack.copy());
        }
    }

    boolean portable() { return armory == null; }

    public ArmoryStorage storage() {
        return draft;
    }

    public ServerPlayer player() {
        return player;
    }

    public List<ItemStack> inventorySnapshot() {
        return inventory.stream().map(ItemStack::copy).toList();
    }

    public ItemStack inventory(int slot) {
        if (slot < 0 || slot >= inventory.size()) {
            throw new IllegalArgumentException("Invalid player inventory slot");
        }
        return inventory.get(slot).copy();
    }

    public void setInventory(int slot, ItemStack stack) {
        if (slot < 0 || slot >= inventory.size()) {
            throw new IllegalArgumentException("Invalid player inventory slot");
        }
        inventory.set(slot, stack.copy());
    }

    public boolean consumeLooseAttachment(String attachmentId, int count) {
        if (count <= 0) {
            return false;
        }
        for (ArmoryStorage.Entry entry : draft.entries()) {
            ItemStack prototype = entry.prototype();
            if (ArmoryItemIdentity.kind(prototype) == ArmoryItemIdentity.Kind.ATTACHMENT
                    && attachmentId.equals(String.valueOf(ArmoryItemIdentity.resourceId(prototype)))
                    && entry.quantity().compareTo(BigInteger.valueOf(count)) >= 0) {
                return draft.consume(entry.id(), BigInteger.valueOf(count));
            }
        }
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.get(slot);
            if (stack.isEmpty() || ArmoryItemIdentity.kind(stack) != ArmoryItemIdentity.Kind.ATTACHMENT
                    || !attachmentId.equals(String.valueOf(ArmoryItemIdentity.resourceId(stack)))
                    || stack.getCount() < count) {
                continue;
            }
            inventory.get(slot).shrink(count);
            return true;
        }
        return false;
    }

    public boolean canConsume(List<Requirement> requirements) {
        List<Supply> supplies = new ArrayList<>();
        for (ArmoryStorage.Entry entry : draft.entries()) {
            supplies.add(new Supply(entry.prototype(), entry.quantity(), entry.id(), -1));
        }
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.get(slot);
            if (!stack.isEmpty()) {
                supplies.add(new Supply(stack, BigInteger.valueOf(stack.getCount()), "", slot));
            }
        }
        long[] required = requirements.stream().mapToLong(Requirement::count).toArray();
        boolean[][] matches = new boolean[supplies.size()][requirements.size()];
        for (int source = 0; source < supplies.size(); source++) {
            for (int demand = 0; demand < requirements.size(); demand++) {
                matches[source][demand] = requirements.get(demand).matches.test(supplies.get(source).stack);
            }
        }
        try {
            MaterialAllocator.allocate(supplies.stream().map(Supply::quantity).toList(), required, matches);
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    public ItemStack find(Predicate<ItemStack> matches) {
        for (ArmoryStorage.Entry entry : draft.entries()) {
            if (matches.test(entry.prototype())) {
                return entry.prototype();
            }
        }
        for (ItemStack stack : inventory) {
            if (!stack.isEmpty() && matches.test(stack)) {
                ItemStack result = stack.copy();
                result.setCount(1);
                return result;
            }
        }
        return ItemStack.EMPTY;
    }

    public void consume(List<Requirement> requirements) {
        List<Supply> supplies = new ArrayList<>();
        for (ArmoryStorage.Entry entry : draft.entries()) {
            supplies.add(new Supply(entry.prototype(), entry.quantity(), entry.id(), -1));
        }
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.get(slot);
            if (!stack.isEmpty()) {
                supplies.add(new Supply(stack, BigInteger.valueOf(stack.getCount()), "", slot));
            }
        }
        long[] required = requirements.stream().mapToLong(Requirement::count).toArray();
        boolean[][] matches = new boolean[supplies.size()][requirements.size()];
        for (int source = 0; source < supplies.size(); source++) {
            for (int demand = 0; demand < requirements.size(); demand++) {
                matches[source][demand] = requirements.get(demand).matches.test(supplies.get(source).stack);
            }
        }
        long[] consumed = MaterialAllocator.allocate(supplies.stream().map(Supply::quantity).toList(), required, matches);
        for (int source = 0; source < supplies.size(); source++) {
            long count = consumed[source];
            if (count == 0) {
                continue;
            }
            Supply supply = supplies.get(source);
            ItemStack remainder = supply.stack.getCraftingRemainingItem();
            if (supply.slot < 0) {
                if (!draft.consume(supply.id, BigInteger.valueOf(count))) {
                    throw new IllegalStateException("Material allocation no longer matches draft inventory");
                }
            } else {
                inventory.get(supply.slot).shrink(Math.toIntExact(count));
            }
            if (!remainder.isEmpty()) {
                draft.deposit(remainder, BigInteger.valueOf(count).multiply(BigInteger.valueOf(remainder.getCount())));
            }
        }
    }

    public void commit() {
        if (committed || actual.revision() != revision || !actual.save().equals(originalStorage)) {
            throw new IllegalArgumentException("军械库已变化，请刷新后重试");
        }
        for (int slot = 0; slot < originalInventory.size(); slot++) {
            if (!ItemStack.matches(originalInventory.get(slot), player.getInventory().getItem(slot))) {
                throw new IllegalArgumentException("背包已变化，请刷新后重试");
            }
        }
        actual.replaceWith(draft);
        for (int slot = 0; slot < inventory.size(); slot++) {
            if (!ItemStack.matches(originalInventory.get(slot), inventory.get(slot))) {
                player.getInventory().setItem(slot, inventory.get(slot));
            }
        }
        player.getInventory().setChanged();
        player.containerMenu.broadcastChanges();
        if (armory != null) {
            armory.setChanged();
            player.serverLevel().updateNeighbourForOutputSignal(armory.getBlockPos(), armory.getBlockState().getBlock());
        }
        committed = true;
    }

    public record Requirement(Predicate<ItemStack> matches, long count) {
        public Requirement {
            if (matches == null || count < 0) {
                throw new IllegalArgumentException("Invalid material requirement");
            }
        }
    }

    private record Supply(ItemStack stack, BigInteger quantity, String id, int slot) { }
}

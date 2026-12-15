package com.sighs.universalarmory.armory;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Iterator;

public final class ArmoryStorage {
    private final Map<String, StoredItem> entries = new LinkedHashMap<>();
    private final Map<String, BigInteger> attachmentUnlocks = new LinkedHashMap<>();
    private final Runnable changed;
    private final Map<String, UUID> leases = new LinkedHashMap<>();
    private long revision;

    public ArmoryStorage(Runnable changed) {
        this.changed = () -> {
            revision++;
            changed.run();
        };
    }

    public long revision() { return revision; }

    public boolean busy(String id) { return leases.containsKey(id); }

    public boolean available(String id, UUID user) {
        return entries.containsKey(id) && (!busy(id) || user.equals(leases.get(id)));
    }

    public String acquire(String id, UUID user) {
        if (!available(id, user)) throw new IllegalArgumentException("库存物品已被占用");
        StoredItem entry = entries.get(id);
        if (entry.quantity.compareTo(BigInteger.ONE) > 0) {
            entry.quantity = entry.quantity.subtract(BigInteger.ONE);
            id = UUID.randomUUID().toString();
            entries.put(id, new StoredItem(id, entry.prototype.copy(), BigInteger.ONE));
        }
        leases.put(id, user);
        changed.run();
        return id;
    }

    public void release(String id, UUID user) {
        if (leases.remove(id, user)) changed.run();
    }

    public ItemStack inUse(String id, UUID user) {
        if (!user.equals(leases.get(id))) return ItemStack.EMPTY;
        return entries.get(id).prototype;
    }

    public void dirty() { changed.run(); }

    void copyLeases(ArmoryStorage source) { leases.putAll(source.leases); }

    private void requireIdle(String id) {
        if (busy(id)) throw new IllegalArgumentException("该物品正在使用中");
    }

    public String deposit(ItemStack stack) {
        if (stack.isEmpty()) {
            return "";
        }
        return deposit(stack, BigInteger.valueOf(stack.getCount()));
    }

    public String deposit(ItemStack prototype, BigInteger amount) {
        if (prototype.isEmpty() || amount.signum() <= 0) {
            throw new IllegalArgumentException("A stored item must have a positive quantity");
        }
        if (ArmoryItemIdentity.kind(prototype) == ArmoryItemIdentity.Kind.ATTACHMENT) {
            addUnlock(String.valueOf(ArmoryItemIdentity.resourceId(prototype)), amount);
            return "";
        }
        for (StoredItem entry : entries.values()) {
            if (!busy(entry.id) && ItemStack.isSameItemSameTags(entry.prototype, prototype)) {
                entry.quantity = entry.quantity.add(amount);
                changed.run();
                return entry.id;
            }
        }
        String id = UUID.randomUUID().toString();
        ItemStack normalized = prototype.copy();
        normalized.setCount(1);
        entries.put(id, new StoredItem(id, normalized, amount));
        changed.run();
        return id;
    }

    public ItemStack withdraw(String id, int requested) {
        requireIdle(id);
        StoredItem entry = entries.get(id);
        if (entry == null || requested <= 0) {
            return ItemStack.EMPTY;
        }
        int count = entry.quantity.min(BigInteger.valueOf(Math.min(requested, entry.prototype.getMaxStackSize()))).intValueExact();
        ItemStack result = entry.prototype.copy();
        result.setCount(count);
        entry.quantity = entry.quantity.subtract(BigInteger.valueOf(count));
        if (entry.quantity.signum() == 0) {
            entries.remove(id);
        }
        changed.run();
        return result;
    }

    public List<Entry> entries() {
        return page(0, entries.size());
    }

    public int size() {
        return entries.size() + attachmentUnlocks.size();
    }

    public Map<String, BigInteger> attachmentUnlocks() {
        return Map.copyOf(attachmentUnlocks);
    }

    public BigInteger unlockCount(String id) {
        return attachmentUnlocks.getOrDefault(id, BigInteger.ZERO);
    }

    public void addUnlock(String id, BigInteger amount) {
        if (id == null || id.isBlank() || amount == null || amount.signum() <= 0) {
            return;
        }
        attachmentUnlocks.merge(id, amount, BigInteger::add);
        changed.run();
    }

    public boolean consumeUnlock(String id, BigInteger amount) {
        BigInteger current = attachmentUnlocks.get(id);
        if (current == null || amount.signum() <= 0 || current.compareTo(amount) < 0) {
            return false;
        }
        BigInteger remaining = current.subtract(amount);
        if (remaining.signum() == 0) {
            attachmentUnlocks.remove(id);
        } else {
            attachmentUnlocks.put(id, remaining);
        }
        changed.run();
        return true;
    }

    public void replacePrototype(String id, ItemStack stack) {
        requireIdle(id);
        StoredItem entry = entries.get(id);
        if (entry == null || stack.isEmpty()) {
            throw new IllegalArgumentException("Stored item no longer exists");
        }
        ItemStack normalized = stack.copy();
        normalized.setCount(1);
        entries.put(id, new StoredItem(id, normalized, entry.quantity));
        changed.run();
    }

    public List<Entry> page(int offset, int limit) {
        if (offset < 0 || limit < 0) {
            throw new IllegalArgumentException("Invalid inventory range");
        }
        List<Entry> result = new ArrayList<>();
        int index = 0;
        for (StoredItem entry : entries.values()) {
            if (result.size() >= limit) {
                break;
            }
            if (index++ >= offset) {
                result.add(new Entry(entry.id, entry.prototype.copy(), entry.quantity));
            }
        }
        return List.copyOf(result);
    }

    public ItemStack prototype(String id) {
        StoredItem entry = entries.get(id);
        return entry == null ? ItemStack.EMPTY : entry.prototype.copy();
    }

    public boolean consume(String id, BigInteger amount) {
        requireIdle(id);
        StoredItem entry = entries.get(id);
        if (entry == null || amount.signum() <= 0 || entry.quantity.compareTo(amount) < 0) {
            return false;
        }
        entry.quantity = entry.quantity.subtract(amount);
        if (entry.quantity.signum() == 0) {
            entries.remove(id);
        }
        changed.run();
        return true;
    }

    public void replaceWith(ArmoryStorage replacement) {
        for (String id : leases.keySet()) {
            if (!quantity(id).equals(replacement.quantity(id)) || !ItemStack.matches(prototype(id), replacement.prototype(id))) {
                throw new IllegalArgumentException("该物品正在使用中");
            }
        }
        entries.keySet().retainAll(replacement.entries.keySet());
        for (StoredItem updated : replacement.entries.values()) {
            StoredItem old = entries.get(updated.id);
            if (old == null || !old.quantity.equals(updated.quantity) || !ItemStack.matches(old.prototype, updated.prototype)) {
                entries.put(updated.id, new StoredItem(updated.id, updated.prototype.copy(), updated.quantity));
            }
        }
        attachmentUnlocks.clear();
        attachmentUnlocks.putAll(replacement.attachmentUnlocks);
        changed.run();
    }

    public BigInteger quantity(String id) {
        StoredItem entry = entries.get(id);
        return entry == null ? BigInteger.ZERO : entry.quantity;
    }

    public BigInteger totalQuantity() {
        BigInteger result = BigInteger.ZERO;
        for (StoredItem entry : entries.values()) {
            result = result.add(entry.quantity);
        }
        for (BigInteger count : attachmentUnlocks.values()) {
            result = result.add(count);
        }
        return result;
    }

    public ListTag save() {
        ListTag result = new ListTag();
        for (StoredItem entry : entries.values()) {
            CompoundTag tag = new CompoundTag();
            tag.putString("Id", entry.id);
            tag.put("Item", entry.prototype.save(new CompoundTag()));
            tag.putString("Quantity", entry.quantity.toString());
            result.add(tag);
        }
        for (Map.Entry<String, BigInteger> unlock : attachmentUnlocks.entrySet()) {
            CompoundTag tag = new CompoundTag();
            tag.putString("Unlock", unlock.getKey());
            tag.putString("Quantity", unlock.getValue().toString());
            result.add(tag);
        }
        return result;
    }

    public void load(ListTag serialized) {
        Map<String, StoredItem> loaded = new LinkedHashMap<>();
        Map<String, BigInteger> unlocks = new LinkedHashMap<>();
        for (Tag value : serialized) {
            if (!(value instanceof CompoundTag tag)) {
                throw new IllegalArgumentException("Invalid armory inventory entry");
            }
            if (tag.contains("Unlock")) {
                String id = tag.getString("Unlock");
                BigInteger quantity = new BigInteger(tag.getString("Quantity"));
                if (id.isBlank() || quantity.signum() <= 0) {
                    throw new IllegalArgumentException("Invalid attachment unlock entry: " + id);
                }
                unlocks.merge(id, quantity, BigInteger::add);
                continue;
            }
            String id = tag.getString("Id");
            ItemStack stack = ItemStack.of(tag.getCompound("Item"));
            BigInteger quantity = new BigInteger(tag.getString("Quantity"));
            if (id.isBlank() || stack.isEmpty() || quantity.signum() <= 0 || loaded.containsKey(id)) {
                throw new IllegalArgumentException("Invalid armory inventory entry: " + id);
            }
            stack.setCount(1);
            loaded.put(id, new StoredItem(id, stack, quantity));
        }
        Iterator<StoredItem> iterator = loaded.values().iterator();
        while (iterator.hasNext()) {
            StoredItem entry = iterator.next();
            if (ArmoryItemIdentity.kind(entry.prototype) == ArmoryItemIdentity.Kind.ATTACHMENT) {
                unlocks.merge(String.valueOf(ArmoryItemIdentity.resourceId(entry.prototype)), entry.quantity, BigInteger::add);
                iterator.remove();
            }
        }
        entries.clear();
        entries.putAll(loaded);
        attachmentUnlocks.clear();
        attachmentUnlocks.putAll(unlocks);
    }

    public record Entry(String id, ItemStack prototype, BigInteger quantity) {
    }

    private static final class StoredItem {
        private final String id;
        private ItemStack prototype;
        private BigInteger quantity;

        private StoredItem(String id, ItemStack prototype, BigInteger quantity) {
            this.id = id;
            this.prototype = prototype;
            this.quantity = quantity;
        }
    }
}

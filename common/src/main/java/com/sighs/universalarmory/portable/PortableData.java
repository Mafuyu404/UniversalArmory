package com.sighs.universalarmory.portable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.UUID;

final class PortableData extends SavedData {
    private final CompoundTag devices;

    private PortableData(CompoundTag devices) { this.devices = devices; }

    static PortableData get(ServerPlayer player) {
        return player.server.overworld().getDataStorage().computeIfAbsent(PortableData::new,
                () -> new PortableData(new CompoundTag()), "universalarmory_portable");
    }

    CompoundTag profile(ServerPlayer player, ItemStack item, boolean create) {
        if (!(item.getItem() instanceof PortableItem)) return null;
        var tag = item.getTag();
        String id = tag == null ? "" : tag.getString("Device");
        CompoundTag data = devices.getCompound(id);
        if (!data.isEmpty() && data.getInt("Version") != 1) return null;
        if (!data.isEmpty() && player.getUUID().equals(data.getUUID("Owner"))) return data;
        if (!create) return null;
        id = UUID.randomUUID().toString();
        item.getOrCreateTag().putString("Device", id);
        item.getOrCreateTag().remove("Link");
        item.getOrCreateTag().remove("Rows");
        data = new CompoundTag();
        data.putString("Device", id);
        data.putUUID("Owner", player.getUUID());
        data.putInt("Version", 1);
        devices.put(id, data);
        setDirty();
        return data;
    }

    @Override public CompoundTag save(CompoundTag tag) { return devices.copy(); }
}

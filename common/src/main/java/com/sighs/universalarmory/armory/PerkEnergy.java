package com.sighs.universalarmory.armory;

import com.sighs.universalarmory.Universalarmory;
import com.tacz.guns.api.item.IGun;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.event.AttachCapabilitiesEvent;

public final class PerkEnergy implements ICapabilityProvider, IEnergyStorage {
    private static final ResourceLocation KEY = new ResourceLocation(Universalarmory.MODID, "perk_energy");
    private final ItemStack stack;
    private final LazyOptional<IEnergyStorage> view = LazyOptional.of(() -> this);

    private PerkEnergy(ItemStack stack) { this.stack = stack; }

    public static void attach(AttachCapabilitiesEvent<ItemStack> event) {
        if (!(event.getObject().getItem() instanceof IGun)) return;
        var provider = new PerkEnergy(event.getObject());
        event.addCapability(KEY, provider);
        event.addListener(provider.view::invalidate);
    }

    @Override public <T> LazyOptional<T> getCapability(Capability<T> capability, Direction side) {
        return capability == ForgeCapabilities.ENERGY && getMaxEnergyStored() > 0 ? view.cast() : LazyOptional.empty();
    }

    private IEnergyStorage storage() {
        if (!TaczPerks.installed(stack)) return null;
        try {
            return new TaczPerks(stack).proxy.getCapability(ForgeCapabilities.ENERGY).resolve().orElse(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            PerkRuntime.warn("energy", failure);
            return null;
        }
    }
    private int transfer(int amount, boolean simulate, boolean extract) {
        if (amount <= 0) return 0;
        var energy = storage();
        if (energy == null) return 0;
        int moved = extract ? energy.extractEnergy(amount, simulate) : energy.receiveEnergy(amount, simulate);
        if (moved > 0 && !simulate) {
            var state = stack.getTagElement(TaczPerks.TAG);
            var data = state.getCompound("GunData");
            data.putInt("Energy", energy.getEnergyStored());
            state.put("GunData", data);
        }
        return moved;
    }
    @Override public int receiveEnergy(int amount, boolean simulate) { return transfer(amount, simulate, false); }
    @Override public int extractEnergy(int amount, boolean simulate) { return transfer(amount, simulate, true); }
    @Override public int getEnergyStored() {
        var state = stack.getTagElement(TaczPerks.TAG);
        return state == null ? 0 : state.getCompound("GunData").getInt("Energy");
    }
    @Override public int getMaxEnergyStored() {
        var energy = storage();
        return energy == null ? 0 : energy.getMaxEnergyStored();
    }
    @Override public boolean canExtract() {
        var energy = storage();
        return energy != null && energy.canExtract();
    }
    @Override public boolean canReceive() {
        var energy = storage();
        return energy != null && energy.canReceive();
    }
}

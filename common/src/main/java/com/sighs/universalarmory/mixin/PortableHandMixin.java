package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.portable.ArmedHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class PortableHandMixin {
    @Inject(method = "getItemBySlot", at = @At("HEAD"), cancellable = true)
    private void portableRead(EquipmentSlot slot, CallbackInfoReturnable<ItemStack> result) {
        if (slot != EquipmentSlot.MAINHAND) return;
        ItemStack actual = ArmedHand.get((Player)(Object)this);
        if (actual != null) result.setReturnValue(actual);
    }

    @Inject(method = "setItemSlot", at = @At("HEAD"), cancellable = true)
    private void portableWrite(EquipmentSlot slot, ItemStack next, CallbackInfo result) {
        if (slot == EquipmentSlot.MAINHAND && ArmedHand.set((Player)(Object)this, next)) result.cancel();
    }
}

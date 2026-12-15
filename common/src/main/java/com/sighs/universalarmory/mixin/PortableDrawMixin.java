package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.portable.ArmedHand;
import com.tacz.guns.network.message.ClientMessagePlayerDrawGun;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ClientMessagePlayerDrawGun.class, remap = false)
abstract class PortableDrawMixin {
    @Inject(method = "lambda$handle$0", at = @At("HEAD"), cancellable = true)
    private static void portableDraw(Inventory inventory, int slot, CallbackInfoReturnable<ItemStack> result) {
        ItemStack hand = ArmedHand.get(inventory.player);
        if (hand != null) result.setReturnValue(hand);
    }
}

package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.portable.ArmedHand;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class PortableServerMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handleSetCarriedItem", at = @At("HEAD"), cancellable = true)
    private void portableSlot(ServerboundSetCarriedItemPacket packet, CallbackInfo ci) {
        if (ArmedHand.active(player)) {
            player.connection.send(new ClientboundSetCarriedItemPacket(player.getInventory().selected));
            ci.cancel();
        }
    }

    @Inject(method = "handlePlayerAction", at = @At("HEAD"), cancellable = true)
    private void portableAction(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        if (!ArmedHand.active(player)) return;
        var action = packet.getAction();
        if (action == ServerboundPlayerActionPacket.Action.DROP_ITEM
                || action == ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS
                || action == ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND) ci.cancel();
    }
}

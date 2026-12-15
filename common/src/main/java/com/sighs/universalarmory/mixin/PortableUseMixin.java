package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.portable.client.PortableClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class PortableUseMixin {
    @Inject(method = "handleKeybinds", at = @At("HEAD"), cancellable = true)
    private void portableUsing(CallbackInfo ci) {
        if (PortableClient.holdUse()) ci.cancel();
    }
}

package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.portable.client.PortableClient;
import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = KeyboardHandler.class, priority = 2000)
abstract class PortableKeyboardMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void portableKey(long window, int key, int scan, int action, int mods, CallbackInfo ci) {
        if (PortableClient.key(window, key, scan, action, false)) ci.cancel();
    }
}

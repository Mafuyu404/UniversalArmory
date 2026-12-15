package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.portable.client.PortableClient;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = MouseHandler.class, priority = 2000)
abstract class PortableMouseMixin {
    @Shadow private double accumulatedDX;
    @Shadow private double accumulatedDY;

    @Inject(method = "onPress", at = @At("HEAD"), cancellable = true)
    private void portablePress(long window, int button, int action, int mods, CallbackInfo ci) {
        if (PortableClient.key(window, button, 0, action, true)) ci.cancel();
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void portableScroll(long window, double x, double y, CallbackInfo ci) {
        if (PortableClient.scroll(y)) ci.cancel();
    }

    @Inject(method = "turnPlayer", at = @At("HEAD"), cancellable = true)
    private void portableTurn(CallbackInfo ci) {
        if (PortableClient.pointer(accumulatedDX, accumulatedDY)) {
            accumulatedDX = accumulatedDY = 0;
            ci.cancel();
        }
    }
}

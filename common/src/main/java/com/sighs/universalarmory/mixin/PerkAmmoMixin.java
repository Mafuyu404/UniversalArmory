package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.armory.PerkRuntime;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.atsuishio.superbwarfare.data.gun.GunData", remap = false)
abstract class PerkAmmoMixin implements com.sighs.universalarmory.armory.TaczPerks.BridgedData {
    @org.spongepowered.asm.mixin.Unique private java.util.function.IntSupplier ua$version;
    @org.spongepowered.asm.mixin.Shadow private int cachedStructuralVersion;

    @Override public void ua$bridge(java.util.function.IntSupplier version) { ua$version = version; }

    // A JS modifier can query the same GunData. Nested reads must see the in-progress PMC, not reset it.
    @Inject(method = "get(Lcom/atsuishio/superbwarfare/data/gun/GunProp;)Ljava/lang/Object;",
            at = @At(value = "INVOKE", target = "Lcom/atsuishio/superbwarfare/perk/Perk;modifyProperty(Lcom/atsuishio/superbwarfare/data/PMC;)V"))
    private void ua$nestedRead(CallbackInfoReturnable<Object> result) {
        if (ua$version != null) cachedStructuralVersion = ua$version.getAsInt();
    }

    @Inject(method = "countBackupAmmo(Lnet/minecraft/world/entity/Entity;)I", at = @At("HEAD"), cancellable = true, require = 0)
    private void ua$count(Entity entity, CallbackInfoReturnable<Integer> result) {
        int count = PerkRuntime.reserve(this, entity, Integer.MAX_VALUE, false);
        if (count >= 0) result.setReturnValue(count);
    }
    @Inject(method = "consumeBackupAmmo(Lnet/minecraft/world/entity/Entity;I)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void ua$consume(Entity entity, int amount, CallbackInfo ci) {
        if (PerkRuntime.reserve(this, entity, amount, true) >= 0) ci.cancel();
    }
}

package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.armory.PerkRuntime;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.atsuishio.superbwarfare.entity.projectile.ProjectileEntity", remap = false)
abstract class PerkCollisionMixin implements PerkRuntime.CollisionView {
    @Shadow public abstract boolean isPenetrating();
    @Shadow public abstract boolean isBeast();
    @Shadow public abstract void setLife(int ticks);
    @Unique private PerkRuntime.BoundBullet ua$carrier;

    @Override public boolean ua$bindCollision(PerkRuntime.BoundBullet bullet) {
        if (!isPenetrating() && !isBeast()) return false;
        ua$carrier = bullet;
        setLife(Integer.MAX_VALUE);
        return true;
    }

    @Inject(method = "performOnHit", at = @At("HEAD"), cancellable = true)
    private void ua$normalHit(Entity target, float damage, boolean headshot, double knockback, CallbackInfo ci) {
        if (ua$carrier == null) return;
        ua$carrier.ua$impact(target, headshot);
        ci.cancel();
    }
}

package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.armory.PerkRuntime;
import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.resource.pojo.data.gun.BulletData;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.util.TacHitResult;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = EntityKineticBullet.class, remap = false)
abstract class PerkBulletMixin implements PerkRuntime.BoundBullet {
    @org.spongepowered.asm.mixin.Shadow private float armorIgnore;
    @org.spongepowered.asm.mixin.Shadow private float gravity;
    @org.spongepowered.asm.mixin.Unique private PerkRuntime.Shot ua$shot;

    @Override public PerkRuntime.Shot ua$shot() { return ua$shot; }
    @org.spongepowered.asm.mixin.Unique private float ua$waterResistance = Float.NaN;

    @org.spongepowered.asm.mixin.injection.ModifyConstant(method = {"tick", "m_8119_"},
            constant = @org.spongepowered.asm.mixin.injection.Constant(floatValue = 0.4f))
    private float ua$waterDrag(float original) {
        return Float.isFinite(ua$waterResistance) ? ua$waterResistance : original;
    }

    @Inject(method = "writeSpawnData", at = @At("RETURN"))
    private void ua$writeDrag(net.minecraft.network.FriendlyByteBuf buffer, CallbackInfo ci) {
        if (Float.isFinite(ua$waterResistance)) {
            buffer.writeInt(0x55415752);
            buffer.writeFloat(ua$waterResistance);
        }
    }

    @Inject(method = "readSpawnData", at = @At("RETURN"))
    private void ua$readDrag(net.minecraft.network.FriendlyByteBuf buffer, CallbackInfo ci) {
        if (buffer.readableBytes() >= 8 && buffer.getInt(buffer.readerIndex()) == 0x55415752) {
            buffer.skipBytes(4);
            ua$waterResistance = buffer.readFloat();
        }
    }

    @org.spongepowered.asm.mixin.Shadow protected abstract void onHitEntity(TacHitResult hit, Vec3 start, Vec3 end);

    @Override public void ua$impact(Entity target, boolean headshot) {
        var bullet = (EntityKineticBullet)(Object)this;
        var start = bullet.position();
        var end = start.add(bullet.getDeltaMovement());
        var hit = target.getBoundingBox().clip(start, end).orElse(target.position());
        onHitEntity(new TacHitResult(new EntityKineticBullet.EntityResult(target, hit, headshot)), start, end);
    }

    @Inject(method = "onBulletTick", at = @At("HEAD"), cancellable = true)
    private void ua$trace(CallbackInfo ci) {
        if (ua$shot != null && ua$shot.trace((EntityKineticBullet)(Object)this)) ci.cancel();
    }

    @Inject(method = "<init>(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/resources/ResourceLocation;Lnet/minecraft/resources/ResourceLocation;Lnet/minecraft/resources/ResourceLocation;ZLcom/tacz/guns/resource/pojo/data/gun/GunData;Lcom/tacz/guns/resource/pojo/data/gun/BulletData;)V", at = @At("RETURN"))
    private void ua$bind(EntityType<?> type, Level world, LivingEntity owner, ItemStack stack, ResourceLocation a,
                         ResourceLocation b, ResourceLocation c, boolean flag, GunData gun, BulletData bullet, CallbackInfo ci) {
        if (world.isClientSide) return;
        ua$shot = PerkRuntime.bind((EntityKineticBullet)(Object)this, owner, stack, armorIgnore);
        if (ua$shot == null) return;
        gravity = ua$shot.gravity(gravity);
        if (ua$shot.waterResistance() != 0.4f) ua$waterResistance = ua$shot.waterResistance();
    }
}

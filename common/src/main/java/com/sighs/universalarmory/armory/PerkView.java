package com.sighs.universalarmory.armory;

import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.entity.IGunOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.event.ViewportEvent;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

public final class PerkView {
    private PerkView() {}
    private static Bindings bindings;
    private static TaczPerks held;
    private static Entity target;
    private static int slot = -1;
    private static boolean unavailable;

    private static final class Bindings {
        final Class<?> handler = TaczPerks.sbw("event.ClientEventHandler");
        final Object instance = handler.getField("INSTANCE").get(null);
        final Method update = handler.getMethod("onFovUpdate", ViewportEvent.ComputeFov.class);
        final Field drawTime = handler.getField("drawTime");
        final Field zoom = handler.getField("zoom");
        final Field lock = handler.getField("lockedEntity");
        final Field fov = handler.getField("currentFov");
        final Field scale = handler.getField("customZoom");
        final Field lastX = handler.getDeclaredField("lastX");
        final Field lastY = handler.getDeclaredField("lastY");
        Bindings() throws ReflectiveOperationException {
            lastX.setAccessible(true);
            lastY.setAccessible(true);
        }

        void apply(ViewportEvent.ComputeFov event) throws ReflectiveOperationException {
            Object oldTarget = lock.get(null);
            boolean oldZoom = zoom.getBoolean(null);
            double oldFov = fov.getDouble(null), oldScale = scale.getDouble(null), original = event.getFOV();
            float x = lastX.getFloat(null), y = lastY.getFloat(null);
            double oldDraw = drawTime.getDouble(null);
            try {
                drawTime.setDouble(null, 0d);
                zoom.setBoolean(null, true);
                lock.set(null, target);
                update.invoke(instance, event);
                target = (Entity)lock.get(null);
            } finally {
                event.setFOV(original);
                lock.set(null, oldTarget);
                drawTime.setDouble(null, oldDraw);
                zoom.setBoolean(null, oldZoom);
                fov.setDouble(null, oldFov);
                scale.setDouble(null, oldScale);
                lastX.setFloat(null, x);
                lastY.setFloat(null, y);
            }
        }
    }

    public static void reset() {
        held = null;
        target = null;
        slot = -1;
    }

    public static void update(ViewportEvent.ComputeFov event) {
        if (!event.usedConfiguredFov() || unavailable) return;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.screen != null || mc.getCameraEntity() != player || !player.isAlive()
                || !TaczPerks.installed(player.getMainHandItem()) || !IClientPlayerGunOperator.fromLocalPlayer(player).isAim()
                || IGunOperator.fromLivingEntity(player).getSynDrawCoolDown() > 0) {
            reset();
            return;
        }
        try {
            if (bindings == null) bindings = new Bindings();
            ItemStack stack = player.getMainHandItem();
            if (held == null || slot != player.getInventory().selected || !sameConfig(held.real, stack)
                    || target != null && target.level() != player.level()) {
                target = null;
                held = new TaczPerks(stack.copy());
                held.setAiming(true);
                slot = player.getInventory().selected;
            }
            new PreviewHand(player, held.proxy).render(() -> {
                try { bindings.apply(event); }
                catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            reset();
            unavailable = true;
            LoggerFactory.getLogger(PerkView.class).warn("SBW view callback unavailable", failure);
        }
    }

    private static boolean sameConfig(ItemStack a, ItemStack b) {
        return TaczPerks.installed(a) && ArmoryItemIdentity.resourceId(a).equals(ArmoryItemIdentity.resourceId(b))
                && a.getTagElement(TaczPerks.TAG).getString("Configuration").equals(b.getTagElement(TaczPerks.TAG).getString("Configuration"));
    }
}

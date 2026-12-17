package com.sighs.universalarmory.armory;

import net.minecraft.world.item.ItemStack;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public record SbwProfile(Map<String, Double> stats, ItemStack ammo, int loaded, String gunType) {
    private static final String BASE = "com.atsuishio.superbwarfare.data.gun.";
    private static final java.util.Set<String> KEYS = java.util.Set.of(
            "DAMAGE", "RPM", "WEIGHT", "MAGAZINE", "RECOIL_X", "RECOIL_Y", "SPREAD", "DEFAULT_ZOOM");
    private static final SbwProfile EMPTY = new SbwProfile(Map.of(), ItemStack.EMPTY, 0, "");

    public static String gunType(ItemStack stack) {
        if (!ArmoryItemIdentity.isSuperbWarfareGun(stack)) return "";
        try {
            ClassLoader loader = stack.getItem().getClass().getClassLoader();
            var gun = loader.loadClass(BASE + "GunData");
            var prop = loader.loadClass(BASE + "GunProp");
            Object data = gun.getMethod("from", ItemStack.class).invoke(null, stack.copy());
            Object value = gun.getMethod("get", prop).invoke(data, prop.getField("GUN_TYPE").get(null));
            return value instanceof Enum<?> category ? "SBW:" + category.name() : "";
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            LoggerFactory.getLogger(SbwProfile.class).debug("SBW gun category unavailable", unavailable);
            return "";
        }
    }

    static void refill(ItemStack stack, ArmoryTransaction transaction, boolean portable) {
        var profile = read(stack);
        int capacity = profile.stats.getOrDefault("MAGAZINE", 0.0).intValue();
        if (profile.stats.isEmpty()) throw new IllegalArgumentException("SBW 枪械数据尚未就绪，暂不能由军械库补弹");
        if (capacity <= profile.loaded || profile.loaded < 0) throw new IllegalArgumentException("弹匣已满或容量数据无效");
        if (profile.ammo.isEmpty()) throw new IllegalArgumentException("该补给类型需由 SBW 处理");
        try {
            ClassLoader loader = stack.getItem().getClass().getClassLoader();
            Class<?> gun = loader.loadClass(BASE + "GunData");
            Object data = gun.getMethod("from", ItemStack.class).invoke(null, stack);
            Object consumer = gun.getMethod("selectedAmmoConsumer").invoke(data);
            int amount = (int) consumer.getClass().getMethod("getLoadAmount").invoke(consumer);
            Object item = profile.ammo.getItem();
            if (amount != 1 || (boolean) gun.getMethod("useBackpackAmmo").invoke(data)
                    || (boolean) gun.getMethod("reloading").invoke(data)
                    || (int) item.getClass().getMethod("getAmmoToAdd").invoke(item) != 1) {
                throw new IllegalArgumentException("该补给类型需由 SBW 处理");
            }
            if (portable) {
                int supplied = com.sighs.universalarmory.portable.ArmoryAmmoSource.take(transaction.storage(),
                        ArmoryItemIdentity.resourceId(profile.ammo), capacity - profile.loaded, true);
                if (supplied == 0) throw new IllegalArgumentException("军械库没有可用的 SBW 弹药");
                capacity = profile.loaded + supplied;
            } else {
                transaction.consume(List.of(new ArmoryTransaction.Requirement(
                        s -> ItemStack.isSameItemSameTags(s, profile.ammo), capacity - profile.loaded)));
            }
            Object count = gun.getField("ammo").get(data);
            count.getClass().getMethod("set", int.class).invoke(count, capacity);
            gun.getMethod("save").invoke(data);
            if (read(stack).loaded != capacity) throw new IllegalArgumentException("SBW 补给未生效");
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalArgumentException("SBW 不支持该补给类型", failure);
        }
    }

    public static SbwProfile read(ItemStack stack) {
        if (!ArmoryItemIdentity.isSuperbWarfareGun(stack)) return EMPTY;
        Map<String, Double> values = new HashMap<>();
        try {
            ClassLoader loader = stack.getItem().getClass().getClassLoader();
            Class<?> gun = loader.loadClass(BASE + "GunData");
            Class<?> prop = loader.loadClass(BASE + "GunProp");
            var registryId = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem());
            var definitions = (Map<?, ?>) loader.loadClass("com.atsuishio.superbwarfare.data.CustomData")
                    .getField("GUN_DATA").get(null);
            if (registryId == null || !definitions.containsKey(registryId.toString())) return EMPTY;
            Object data = gun.getMethod("from", ItemStack.class).invoke(null, stack.copy());
            var get = gun.getMethod("get", prop);
            Object gunType = get.invoke(data, prop.getField("GUN_TYPE").get(null));
            String category = gunType instanceof Enum<?> value ? "SBW:" + value.name() : "";
            for (String key : KEYS) {
                Object value = get.invoke(data, prop.getField(key).get(null));
                if (value instanceof Number n && Double.isFinite(n.doubleValue())) values.put(key, n.doubleValue());
            }
            Object count = gun.getField("ammo").get(data);
            int loaded = (int) count.getClass().getMethod("get").invoke(count);
            Object consumer = gun.getMethod("selectedAmmoConsumer").invoke(data);
            String type = ((Enum<?>) consumer.getClass().getMethod("getType").invoke(consumer)).name();
            ItemStack ammo = ItemStack.EMPTY;
            if (type.equals("PLAYER_AMMO")) {
                Object ammoType = consumer.getClass().getMethod("getPlayerAmmoType").invoke(consumer);
                if (ammoType != null) ammo = (ItemStack) ammoType.getClass().getMethod("getItemStack").invoke(ammoType);
            } else if (type.equals("ITEM")) {
                ammo = (ItemStack) consumer.getClass().getMethod("stack").invoke(consumer);
            }
            return new SbwProfile(Map.copyOf(values), ArmoryItemIdentity.isSuperbWarfareAmmo(ammo) ? ammo.copy() : ItemStack.EMPTY, loaded, category);
        } catch (ReflectiveOperationException | LinkageError failure) {
            LoggerFactory.getLogger(SbwProfile.class).debug("SBW profile unavailable", failure);
            return new SbwProfile(Map.copyOf(values), ItemStack.EMPTY, 0, "");
        }
    }
}

package com.sighs.universalarmory.armory;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.util.AttachmentDataUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.reflect.Proxy;
import java.util.*;

/** SBW sees an isolated native stack, not the TaCZ item's attachments or magazine tags. */
public final class TaczPerks {
    public static final String TAG = "UniversalArmoryPerks";
    static final String BASE = "com.atsuishio.superbwarfare.";
    private record Donor(String id, Object definition, PerkRules.Policy policy, Set<ResourceLocation> candidates) {}
    private static final ThreadLocal<Map<String, Donor>> DONORS = ThreadLocal.withInitial(HashMap::new);
    public static boolean enabled() { return ModList.get().isLoaded("superbwarfare"); }
    public static boolean installed(ItemStack stack) {
        var tag = stack.getTagElement(TAG);
        return tag != null && !tag.getCompound("Perks").isEmpty() && enabled() && IGun.getIGunOrNull(stack) != null;
    }
    static Class<?> sbw(String name) throws ClassNotFoundException { return Class.forName(BASE + name); }
    private static Donor resolve(String type) throws ReflectiveOperationException {
        var policy = PerkRules.current();
        String category = policy.category(type);
        Map<?, ?> definitions = (Map<?, ?>) sbw("data.CustomData").getField("GUN_DATA").get(null);
        var cached = DONORS.get().get(category);
        if (cached != null && cached.policy == policy && definitions.get(cached.id) == cached.definition) return cached;
        var getter = sbw("data.gun.DefaultGunData").getMethod("getGunType");
        var candidates = new HashSet<ResourceLocation>();
        String bestId = null;
        int count = -1;
        for (var e : definitions.entrySet()) {
            if (!(getter.invoke(e.getValue()) instanceof Enum<?> kind) || !kind.name().equals(category)) continue;
            String id = e.getKey().toString();
            var key = ResourceLocation.tryParse(id);
            if (key == null || !ForgeRegistries.ITEMS.containsKey(key)) continue;
            var sample = new ItemStack(ForgeRegistries.ITEMS.getValue(key));
            if (!ArmoryItemIdentity.isSuperbWarfareGun(sample)) continue;
            Object data = sbw("data.gun.GunData").getMethod("from", ItemStack.class).invoke(null, sample);
            var available = (List<?>) data.getClass().getMethod("availablePerks").invoke(data);
            for (Object perk : available) {
                if (perk != null && perk.getClass().getMethod("getItem").invoke(perk) != null) candidates.add(SbwPerks.id(perk));
            }
            if (available.size() > count || available.size() == count && id.compareTo(bestId) < 0) {
                bestId = id;
                count = available.size();
            }
        }
        if (bestId == null) throw new IllegalArgumentException("没有匹配的 SBW 枪种：" + type);
        var donor = new Donor(bestId, definitions.get(bestId), policy, Set.copyOf(candidates));
        DONORS.get().put(category, donor);
        return donor;
    }
    final String type;
    final com.tacz.guns.resource.pojo.data.gun.GunData model;
    final Set<ResourceLocation> candidates;
    final ItemStack real, proxy;
    final Object data;
    final IGun gun;
    final int capacity;
    final float baseGravity;
    final boolean heatDrivenRate;
    private final Object defaults;
    TaczPerks(ItemStack real) throws ReflectiveOperationException { this(real, null, null); }
    TaczPerks(ItemStack real, com.tacz.guns.resource.pojo.data.gun.ExplosionData explosion, Float headshot) throws ReflectiveOperationException {
        this.real = real;
        gun = IGun.getIGunOrNull(real);
        if (!enabled() || gun == null) throw new IllegalArgumentException("需要同时安装 TaCZ 与卓越前线");
        var index = TimelessAPI.getCommonGunIndex(gun.getGunId(real)).orElseThrow(() -> new IllegalArgumentException("枪械数据尚未加载"));
        type = index.getPojo().getType();
        model = index.getGunData();
        var donor = resolve(type);
        candidates = donor.candidates;
        proxy = new ItemStack(ForgeRegistries.ITEMS.getValue(new ResourceLocation(donor.id)));
        var state = real.getTagElement(TAG);
        // GunData reads properties in its constructor, before the reentrancy guard can be installed.
        if (state != null) {
            var progress = state.getCompound("GunData").copy();
            if (progress.contains("Energy")) {
                proxy.getOrCreateTag().putInt("Energy", progress.getInt("Energy"));
                progress.remove("Energy");
            }
            proxy.getOrCreateTag().put("GunData", progress);
        }
        proxy.getOrCreateTagElement("GunData").putInt("Ammo", gun.getCurrentAmmoCount(real));
        var info = index.getGunData();
        capacity = AttachmentDataUtils.getAmmoCountWithAttachment(real, info);
        defaults = donor.definition.getClass().getMethod("copy").invoke(donor.definition);
        var cls = defaults.getClass();
        cls.getMethod("setMagazine", int.class).invoke(defaults, capacity);
        cls.getMethod("setRpm", int.class).invoke(defaults, info.getRoundsPerMinute());
        var melee = info.getMeleeData() == null ? null : info.getMeleeData().getDefaultMeleeData();
        if (melee != null) cls.getMethod("setMeleeDamage", double.class).invoke(defaults, melee.getDamage());
        baseGravity = info.getBulletData() == null ? 0 : info.getBulletData().getGravity();
        if (info.getBulletData() != null) {
            cls.getMethod("setGravity", double.class).invoke(defaults, baseGravity);
            cls.getField("velocity").setDouble(defaults, info.getBulletData().getSpeed() / 20d);
            cls.getMethod("setProjectileAmount", int.class).invoke(defaults, Math.max(1, info.getBulletData().getBulletAmount()));
            cls.getField("damage").setDouble(defaults, info.getBulletData().getDamageAmount());
            var extra = info.getBulletData().getExtraDamage();
            cls.getMethod("setBypassesArmor", double.class).invoke(defaults, extra == null ? 0d : extra.getArmorIgnore());
            double multiplier = headshot != null ? headshot : extra == null ? 1d : extra.getHeadShotMultiplier();
            cls.getMethod("setHeadshot", double.class).invoke(defaults, multiplier);
        }
        heatDrivenRate = info.hasHeatData() && info.getHeatData().getMaxRpmMod() > info.getHeatData().getMinRpmMod();
        if (info.hasHeatData()) {
            cls.getMethod("setHeatPerShoot", double.class).invoke(defaults, info.getHeatData().getHeatPerShot());
            cls.getMethod("setNaturalCooldown", double.class).invoke(defaults, info.getHeatData().getCoolingMultiplier());
        }
        cls.getMethod("setUnderwaterMotionScale", float.class).invoke(defaults, PerkRuntime.WATER_RETENTION);
        boolean explosive = explosion != null && explosion.isExplode();
        cls.getMethod("setExplosionDamage", double.class).invoke(defaults, explosive ? explosion.getDamage() : 0d);
        cls.getMethod("setExplosionRadius", double.class).invoke(defaults, explosive ? explosion.getRadius() : 0d);
        var gd = sbw("data.gun.GunData");
        data = gd.getMethod("from", ItemStack.class).invoke(null, proxy);
        var fn = Class.forName("kotlin.jvm.functions.Function0");
        Object supplier = Proxy.newProxyInstance(fn.getClassLoader(), new Class<?>[]{fn}, (obj, method, args) -> switch (method.getName()) {
            case "invoke" -> defaults;
            case "hashCode" -> System.identityHashCode(obj);
            case "equals" -> obj == args[0];
            default -> "TaCZ gun data";
        });
        if (state != null) ((CompoundTag)gd.getField("perkTag").get(data)).merge(state.getCompound("Perks").copy());
        gd.getMethod("updateDefaultDataSupplier", fn).invoke(data, supplier);
        Object version = gd.getField("nbtVersion").get(data);
        var structural = version.getClass().getMethod("getStructural");
        ((BridgedData)data).ua$bridge(() -> {
            try { return (int)structural.invoke(version); }
            catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
        });
    }
    public interface BridgedData {
        void ua$bridge(java.util.function.IntSupplier version);
    }
    void setAiming(boolean aiming) throws ReflectiveOperationException {
        var zooming = data.getClass().getField("zooming").get(data);
        zooming.getClass().getMethod("set", boolean.class).invoke(zooming, aiming);
    }
    double property(String name) throws ReflectiveOperationException {
        var prop = sbw("data.gun.GunProp");
        return ((Number)data.getClass().getMethod("get", prop).invoke(data, prop.getField(name).get(null))).doubleValue();
    }
    void save() throws ReflectiveOperationException {
        data.getClass().getMethod("save").invoke(data);
        var tag = new CompoundTag();
        var perks = proxy.getTagElement("Perks");
        if (perks != null && !perks.isEmpty()) tag.put("Perks", perks.copy());
        var progress = proxy.getTagElement("GunData");
        var out = new CompoundTag();
        var charge = proxy.getTag();
        if (charge != null && charge.getInt("Energy") > 0) out.putInt("Energy", charge.getInt("Energy"));
        if (progress != null) for (var field : List.of("Level", "Exp", "CustomRPM", "LastShot")) {
            if (progress.contains(field)) out.put(field, progress.get(field).copy());
        }
        if (progress != null && perks != null && !perks.isEmpty() && progress.getDouble("Heat") > 0) {
            out.putDouble("Heat", progress.getDouble("Heat"));
            if (progress.getBoolean("OverHeat")) out.putBoolean("OverHeat", true);
        }
        if (!out.isEmpty()) tag.put("GunData", out);
        var previous = real.getTagElement(TAG);
        if (previous != null && previous.contains("Configuration")) tag.putString("Configuration", previous.getString("Configuration"));
        if (tag.isEmpty()) real.removeTagKey(TAG);
        else if (!tag.equals(real.getTagElement(TAG))) real.getOrCreateTag().put(TAG, tag);
    }
}

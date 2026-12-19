package com.sighs.universalarmory.armory;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import java.math.BigInteger;
import java.util.*;
import java.util.function.Supplier;

public final class SbwPerks {
    private SbwPerks() {}
    private static final String BASE = "com.atsuishio.superbwarfare.";
    public enum Type {
        AMMO("子弹"), FUNCTIONAL("功能"), DAMAGE("伤害");
        public final String label;
        Type(String label) { this.label = label + "模组"; }
    }
    public record Pick(ResourceLocation item, int level) {
        public Pick {
            if (item == null || level < 1 || level > 20) throw new IllegalArgumentException("模组或等级无效");
        }
        public ItemStack stack() { return new ItemStack(Objects.requireNonNull(ForgeRegistries.ITEMS.getValue(item))); }
    }
    public record State(int total, Map<Type, Pick> picks, Map<Type, List<ResourceLocation>> choices) {
        public int free() { return total - picks.values().stream().mapToInt(p -> p.level - 1).sum(); }
        public String code() {
            var out = new StringJoiner(",");
            for (Type type : Type.values()) {
                Pick pick = picks.get(type);
                out.add(pick == null ? "-" : pick.item + "@" + pick.level);
            }
            return out.toString();
        }
        public ItemStack preview(ItemStack shown, Type type, Pick pick) {
            var next = new EnumMap<Type, Pick>(Type.class);
            next.putAll(picks);
            if (pick == null) next.remove(type); else next.put(type, pick);
            ItemStack copy = shown.copy();
            apply(copy, new State(total, next, choices).code(), null, 1, false);
            return copy;
        }
    }
    public static boolean isItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        for (Class<?> c = stack.getItem().getClass(); c != null; c = c.getSuperclass())
            if (c.getName().equals(BASE + "item.misc.PerkItem")) return true;
        return false;
    }
    private static Object call(Object obj, String name) throws ReflectiveOperationException {
        return obj.getClass().getMethod(name).invoke(obj);
    }
    private static Type type(Object perk) throws ReflectiveOperationException {
        return Type.valueOf(((Enum<?>)call(perk, "getType")).name());
    }
    public static String label(ItemStack stack) {
        try { return type(call(stack.getItem(), "getPerk")).label; }
        catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { return "武器模组"; }
    }
    static ResourceLocation id(Object perk) throws ReflectiveOperationException {
        Object supplier = call(perk, "getItem");
        if (!(supplier instanceof Supplier<?> s) || !(s.get() instanceof Item item) || call(item, "getPerk") != perk)
            throw new IllegalArgumentException("模组没有对应物品");
        return Objects.requireNonNull(ForgeRegistries.ITEMS.getKey(item));
    }
    private static final class Access {
        final Object data, perks;
        final TaczPerks bridge;
        final Class<?> perkClass, typeClass;
        Access(ItemStack gun) throws ReflectiveOperationException {
            var loader = gun.getItem().getClass().getClassLoader();
            var cls = loader.loadClass(BASE + "data.gun.GunData");
            bridge = ArmoryItemIdentity.isSuperbWarfareGun(gun) ? null : new TaczPerks(gun);
            data = bridge == null ? cls.getMethod("from", ItemStack.class).invoke(null, gun) : bridge.data;
            perks = cls.getField("perk").get(data);
            perkClass = loader.loadClass(BASE + "perk.Perk");
            typeClass = loader.loadClass(BASE + "perk.Perk$Type");
        }
        State read() throws ReflectiveOperationException {
            int total = (int)call(data.getClass().getField("level").get(data), "get");
            var picks = new EnumMap<Type, Pick>(Type.class);
            var choices = new EnumMap<Type, List<ResourceLocation>>(Type.class);
            for (Type t : Type.values()) {
                Object key = typeClass.getField(t.name()).get(null);
                var list = (List<?>)perks.getClass().getMethod("getInstances", typeClass).invoke(perks, key);
                if (list.size() > 1) throw new IllegalArgumentException("同类多模组配置仅支持查看");
                if (!list.isEmpty()) {
                    Object instance = list.get(0);
                    Object perk = call(instance, "perk");
                    if (type(perk) != t) throw new IllegalArgumentException("模组类型异常");
                    picks.put(t, new Pick(id(perk), (short)call(instance, "level")));
                }
                choices.put(t, new ArrayList<>());
            }
            if (bridge != null) {
                for (var key : PerkRules.current().choices(bridge)) {
                    var item = ForgeRegistries.ITEMS.getValue(key);
                    if (item == null || !isItem(new ItemStack(item))) continue;
                    var perk = call(item, "getPerk");
                    if (key.equals(id(perk))) choices.get(type(perk)).add(key);
                }
            } else for (Object perk : (List<?>)call(data, "availablePerks")) {
                if (perk == null || call(perk, "getItem") == null) continue;
                var ids = choices.get(type(perk));
                var key = id(perk);
                if (!ids.contains(key)) ids.add(key);
            }
            return new State(total, picks, choices);
        }
    }
    public static State read(ItemStack stack) {
        try { return new Access(stack.copy()).read(); }
        catch (ReflectiveOperationException | LinkageError ex) { throw new IllegalArgumentException("无法读取 SBW 模组", ex); }
    }
    public static String export(ItemStack stack) {
        try {
            var state = read(stack);
            return state.picks.isEmpty() && state.choices.values().stream().allMatch(List::isEmpty) ? null : state.code();
        } catch (IllegalArgumentException unavailable) { return null; }
    }
    public static void counts(CompoundTag view, ArmoryStorage storage, List<ItemStack> inventory) {
        var counts = new CompoundTag();
        for (var e : storage.entries()) if (isItem(e.prototype()) && !storage.busy(e.id()))
            add(counts, e.prototype(), e.quantity());
        for (var stack : inventory) if (isItem(stack)) add(counts, stack, BigInteger.valueOf(stack.getCount()));
        view.put("PerkStock", counts);
    }
    private static void add(CompoundTag counts, ItemStack stack, BigInteger amount) {
        if (stack.hasTag()) return;
        String key = ArmoryItemIdentity.resourceId(stack).toString();
        counts.putString(key, amount.add(counts.contains(key) ? new BigInteger(counts.getString(key)) : BigInteger.ZERO).toString());
    }
    public static void apply(ItemStack gun, String code, ArmoryTransaction tx, long copies, boolean portable) {
        if (code == null) return;
        try {
            var access = new Access(gun);
            var before = access.read();
            if (code.equals(before.code()) && (tx == null || before.free() >= 0)) return;
            String[] parts = code.split(",", -1);
            if (parts.length != 3) throw new IllegalArgumentException("模组槽位不完整");
            var next = new EnumMap<Type, Pick>(Type.class);
            for (Type t : Type.values()) {
                String field = parts[t.ordinal()];
                if (field.equals("-")) continue;
                String[] pair = field.split("@", -1);
                if (pair.length != 2 || !pair[1].matches("[0-9]{1,2}")) throw new IllegalArgumentException("模组格式错误");
                Pick pick = new Pick(ResourceLocation.tryParse(pair[0]), Integer.parseInt(pair[1]));
                if (!before.choices.get(t).contains(pick.item) && !pick.equals(before.picks.get(t)))
                    throw new IllegalArgumentException(t.label + "与当前枪械不兼容：" + pick.item);
                next.put(t, pick);
            }
            var target = new State(before.total, next, before.choices);
            if (tx != null && target.free() < 0) throw new IllegalArgumentException("升级点不足，还差 " + -target.free() + " 点");
            for (Type t : Type.values()) {
                Pick old = before.picks.get(t), pick = next.get(t);
                if (Objects.equals(old, pick)) continue;
                boolean swap = old == null || pick == null || !old.item.equals(pick.item);
                if (swap && old != null) {
                    access.perks.getClass().getMethod("remove", access.perkClass).invoke(access.perks, call(old.stack().getItem(), "getPerk"));
                    if (tx != null) tx.storage().deposit(old.stack(), BigInteger.valueOf(copies));
                }
                if (pick == null) continue;
                Object perk = call(pick.stack().getItem(), "getPerk");
                if (type(perk) != t || access.bridge == null && !(boolean)access.data.getClass().getMethod("canApplyPerk", access.perkClass).invoke(access.data, perk))
                    throw new IllegalArgumentException("模组与目标不兼容");
                if (tx != null && swap) consume(tx, pick.stack(), copies, portable);
                access.perks.getClass().getMethod("set", access.perkClass, short.class).invoke(access.perks, perk, (short)pick.level);
            }
            if (access.bridge == null) call(access.data, "save");
            else {
                access.bridge.save();
                gun.getOrCreateTagElement(TaczPerks.TAG).putString("Configuration", target.code());
                PerkRuntime.resetSpeed(gun);
            }
            if (!read(gun).picks.equals(next)) throw new IllegalArgumentException("模组写入校验失败");
        } catch (ReflectiveOperationException | LinkageError failure) { throw new IllegalArgumentException("SBW 模组不可用", failure); }
    }
    private static void consume(ArmoryTransaction tx, ItemStack item, long copies, boolean portable) {
        for (var entry : tx.storage().entries()) {
            if (!ItemStack.isSameItemSameTags(item, entry.prototype()) || tx.storage().busy(entry.id())) continue;
            var take = entry.quantity().min(BigInteger.valueOf(copies));
            if (tx.storage().consume(entry.id(), take)) copies -= take.longValueExact();
            if (copies == 0) return;
        }
        if (!portable) {
            tx.consume(List.of(new ArmoryTransaction.Requirement(s -> ItemStack.isSameItemSameTags(item, s), copies)));
            return;
        }
        throw new IllegalArgumentException("库存缺少 " + item.getHoverName().getString());
    }
}

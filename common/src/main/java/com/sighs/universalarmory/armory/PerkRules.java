package com.sighs.universalarmory.armory;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.resource.pojo.data.gun.Bolt;
import com.tacz.guns.resource.pojo.data.gun.FeedType;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fml.util.thread.EffectiveSide;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Predicate;

public final class PerkRules extends SimplePreparableReloadListener<PerkRules.Policy> {
    private static final String DIRECTORY = "universalarmory/perk_rules";
    public static final int MAX_BYTES = 262144;
    private static final Policy EMPTY = new Policy(Map.of(), List.of(), "{}");
    private static volatile Policy server = EMPTY, client = EMPTY;

    private enum Action { ALLOW, DENY, REQUIRE, SELECT }
    private record Rule(Action action, Set<ResourceLocation> perks, List<Predicate<Features>> conditions) {
        void apply(Features gun, Set<ResourceLocation> choices) {
            boolean matches = conditions.stream().allMatch(test -> test.test(gun));
            switch (action) {
                case ALLOW -> { if (matches) choices.addAll(perks); }
                case DENY -> { if (matches) choices.removeAll(perks); }
                case REQUIRE -> { if (!matches) choices.removeAll(perks); }
                case SELECT -> { if (matches) choices.addAll(perks); else choices.removeAll(perks); }
            }
        }
    }

    private record Features(ResourceLocation gun, String type, GunData data, int capacity, boolean energy) {
        static Features read(ItemStack stack, ResourceLocation gun, String type, GunData data, int capacity) {
            // A bridge supplied by an already installed perk cannot qualify the gun for its own installation.
            var nativeStack = stack;
            if (stack.getTagElement(TaczPerks.TAG) != null) {
                nativeStack = stack.copy();
                nativeStack.removeTagKey(TaczPerks.TAG);
            }
            boolean energy = nativeStack.getCapability(ForgeCapabilities.ENERGY).resolve()
                    .filter(storage -> storage.getMaxEnergyStored() > 0 && storage.canReceive()).isPresent();
            return new Features(gun, type.toLowerCase(Locale.ROOT), data, capacity, energy);
        }
        int pellets() { return data.getBulletData() == null ? 0 : data.getBulletData().getBulletAmount(); }
        boolean explosive() {
            var bullet = data.getBulletData();
            return bullet != null && bullet.getExplosionData() != null && bullet.getExplosionData().isExplode();
        }
        boolean melee() {
            var melee = data.getMeleeData();
            return melee != null && melee.getDefaultMeleeData() != null && melee.getDefaultMeleeData().getDamage() > 0;
        }
    }

    record Policy(Map<String, String> aliases, List<Rule> rules, String json) {
        String category(String type) {
            return aliases.getOrDefault(type.toLowerCase(Locale.ROOT), type.toUpperCase(Locale.ROOT));
        }
        Set<ResourceLocation> choices(TaczPerks ctx) {
            var result = new TreeSet<>(ctx.candidates);
            var gun = Features.read(ctx.real, ctx.gun.getGunId(ctx.real), ctx.type, ctx.model, ctx.capacity);
            for (var rule : rules) rule.apply(gun, result);
            return result;
        }
    }

    static Policy current() { return EffectiveSide.get().isServer() ? server : client; }
    public static String snapshot() { return server.json; }
    public static void receive(String json) { client = parse(JsonParser.parseString(json).getAsJsonObject()); }
    public static void disconnect() { client = EMPTY; }

    @Override protected Policy prepare(ResourceManager resources, ProfilerFiller profiler) {
        var files = new JsonObject();
        resources.listResources(DIRECTORY, id -> id.getPath().endsWith(".json")).forEach((id, resource) -> {
            try (var reader = resource.openAsReader()) {
                files.add(id.toString(), GsonHelper.parse(reader));
            } catch (IOException | RuntimeException error) {
                throw new IllegalArgumentException("无法读取武器模组规则 " + id, error);
            }
        });
        return parse(files);
    }
    @Override protected void apply(Policy policy, ResourceManager resources, ProfilerFiller profiler) { server = policy; }

    private static Policy parse(JsonObject files) {
        String json = files.toString();
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) throw new IllegalArgumentException("武器模组规则超过 256 KiB");
        var ids = new ArrayList<>(files.keySet());
        ids.sort(Comparator.comparingInt((String id) -> GsonHelper.getAsInt(files.getAsJsonObject(id), "priority", 0))
                .thenComparing(Comparator.naturalOrder()));
        var aliases = new HashMap<String, String>();
        var rules = new ArrayList<Rule>();
        for (var id : ids) {
            try {
                var file = files.getAsJsonObject(id);
                fields(file, Set.of("aliases", "rules", "priority"));
                if (file.has("aliases")) file.getAsJsonObject("aliases").entrySet().forEach(entry ->
                        aliases.put(entry.getKey().toLowerCase(Locale.ROOT), text(entry.getValue()).toUpperCase(Locale.ROOT)));
                if (file.has("rules")) for (var element : file.getAsJsonArray("rules")) {
                    var object = element.getAsJsonObject();
                    fields(object, Set.of("action", "perks", "when"));
                    var action = Action.valueOf(GsonHelper.getAsString(object, "action").toUpperCase(Locale.ROOT));
                    var perks = ids(object.get("perks"));
                    var conditions = new ArrayList<Predicate<Features>>();
                    if (object.has("when")) object.getAsJsonObject("when").entrySet().forEach(entry ->
                            conditions.add(condition(entry.getKey(), entry.getValue())));
                    rules.add(new Rule(action, perks, List.copyOf(conditions)));
                }
            } catch (RuntimeException error) {
                throw new IllegalArgumentException("无效的武器模组规则 " + id + ": " + error.getMessage(), error);
            }
        }
        return new Policy(Map.copyOf(aliases), List.copyOf(rules), json);
    }
    private static void fields(JsonObject object, Set<String> allowed) {
        for (String key : object.keySet()) if (!allowed.contains(key)) throw new IllegalArgumentException("未知字段 " + key);
    }
    private static String text(JsonElement element) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString() || element.getAsString().isBlank())
            throw new IllegalArgumentException("需要非空字符串");
        return element.getAsString();
    }
    private static Set<String> strings(JsonElement value) {
        var result = new HashSet<String>();
        for (var entry : value.getAsJsonArray()) result.add(text(entry));
        if (result.isEmpty()) throw new IllegalArgumentException("列表不能为空");
        return result;
    }
    private static Set<ResourceLocation> ids(JsonElement value) {
        var result = new HashSet<ResourceLocation>();
        for (var key : strings(value)) result.add(new ResourceLocation(key));
        return result;
    }
    private static <E extends Enum<E>> Set<E> enums(Class<E> type, JsonElement value) {
        var result = EnumSet.noneOf(type);
        for (var key : strings(value)) result.add(Enum.valueOf(type, key.toUpperCase(Locale.ROOT)));
        return result;
    }
    private static Predicate<Features> condition(String key, JsonElement value) {
        return switch (key) {
            case "guns" -> { var set = ids(value); yield gun -> set.contains(gun.gun); }
            case "types" -> { var set = strings(value); yield gun -> set.contains(gun.type); }
            case "ammo" -> { var set = ids(value); yield gun -> set.contains(gun.data.getAmmoId()); }
            case "modes" -> { var set = enums(FireMode.class, value); yield gun -> !Collections.disjoint(set, gun.data.getFireModeSet()); }
            case "bolts" -> { var set = enums(Bolt.class, value); yield gun -> set.contains(gun.data.getBolt()); }
            case "feeds" -> { var set = enums(FeedType.class, value); yield gun -> gun.data.getReloadData() != null && set.contains(gun.data.getReloadData().getType()); }
            case "min_projectiles", "max_projectiles", "min_capacity", "max_capacity" -> {
                int limit = value.getAsBigDecimal().intValueExact();
                if (limit < 0) throw new IllegalArgumentException(key);
                yield gun -> {
                    int count = key.endsWith("capacity") ? gun.capacity : gun.pellets();
                    return key.startsWith("min_") ? count >= limit : count <= limit;
                };
            }
            case "heat", "energy", "melee", "explosive" -> {
                if (!value.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException(key);
                boolean expected = value.getAsBoolean();
                yield gun -> expected == switch (key) {
                    case "heat" -> gun.data.hasHeatData() && gun.data.getHeatData().getHeatPerShot() > 0;
                    case "energy" -> gun.energy;
                    case "melee" -> gun.melee();
                    default -> gun.explosive();
                };
            }
            default -> throw new IllegalArgumentException("未知条件 " + key);
        };
    }
}

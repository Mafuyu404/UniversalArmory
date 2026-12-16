package com.sighs.universalarmory.armory;

import net.minecraft.world.item.ItemStack;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class SuperbWarfareAttachmentAdapter {
    private SuperbWarfareAttachmentAdapter() {}

    private enum Part {
        SCOPE("瞄具"), MAGAZINE("弹匣"), BARREL("枪管"), STOCK("枪托"), GRIP("握把");
        final String label;
        final String suffix;
        Part(String label) {
            this.label = label;
            suffix = name().substring(0, 1) + name().substring(1).toLowerCase(Locale.ROOT);
        }
    }

    public record Slot(String id, String label, int selected, List<Integer> choices) {}

    public static List<Slot> slots(ItemStack stack) {
        return inspect(stack, null, 0, false);
    }

    public static boolean apply(ItemStack copy, String id, int value) {
        return id != null && !inspect(copy, id, value, false).isEmpty();
    }

    public static java.util.Map<String, Integer> configuration(ItemStack stack) {
        var result = new java.util.TreeMap<String, Integer>();
        try {
            for (Slot slot : slots(stack.copy())) result.put(slot.id(), slot.selected());
        } catch (IllegalStateException failure) {
            throw new IllegalArgumentException(failure.getMessage(), failure);
        }
        return result;
    }

    public static void configure(ItemStack target, java.util.Map<String, Integer> values, boolean commit) {
        var current = configuration(target);
        if (!ArmoryItemIdentity.isSuperbWarfareGun(target) || !current.keySet().equals(values.keySet())) {
            throw new IllegalArgumentException("SBW 槽位与目标不匹配");
        }
        for (String id : current.keySet()) {
            int value = values.get(id);
            if (current.get(id) == value) continue;
            if (commit) commitChoice(target, id, value);
            else if (!apply(target, id, value)) throw new IllegalArgumentException("无效的 SBW 方案：" + id);
        }
        if (!values.equals(configuration(target))) throw new IllegalArgumentException("SBW 方案组合不可用");
    }

    static void commitChoice(ItemStack stack, String id, int value) {
        if (id.isEmpty() || inspect(stack, id, value, true).isEmpty()) {
            throw new IllegalArgumentException("当前枪械不允许该 SBW 方案，请刷新后重试");
        }
    }

    private static List<Slot> inspect(ItemStack stack, String requested, int value, boolean commit) {
        if (!ArmoryItemIdentity.isSuperbWarfareGun(stack)) return List.of();
        try {
            var loader = stack.getItem().getClass().getClassLoader();
            String base = "com.atsuishio.superbwarfare.";
            Class<?> gun = loader.loadClass(base + "item.gun.GunItem");
            if (!gun.isInstance(stack.getItem())) return List.of();
            Class<?> dataType = loader.loadClass(base + "data.gun.GunData");
            Class<?> type = loader.loadClass(base + "data.gun.value.AttachmentType");
            Object data = dataType.getMethod("from", ItemStack.class).invoke(null, stack);
            if (!(boolean) gun.getMethod("canEditAttachments", dataType).invoke(stack.getItem(), data)) return List.of();
            Object attachment = dataType.getField("attachment").get(data);
            var get = attachment.getClass().getMethod("get", type);
            List<Slot> slots = new ArrayList<>();
            for (Part part : Part.values()) {
                if (requested != null && !requested.equals(part.name())) continue;
                if (!(boolean) gun.getMethod("hasCustom" + part.suffix, dataType).invoke(stack.getItem(), data)) continue;
                int[] valid = (int[]) gun.getMethod("getValid" + part.suffix + "s").invoke(stack.getItem());
                if (valid.length == 0) continue;
                Object key = type.getField(part.name()).get(null);
                int current = (int) get.invoke(attachment, key);
                var choices = Arrays.stream(valid).distinct().sorted().boxed().toList();
                if (requested != null) {
                    if (!choices.contains(value) || current == value) return List.of();
                    // SBW normally returns ammo to a player. Do not mutate live player data outside the storage transaction.
                    if (commit && part == Part.MAGAZINE) {
                        for (String field : List.of("ammo", "virtualAmmo")) {
                            Object counter = dataType.getField(field).get(data);
                            if ((int) counter.getClass().getMethod("get").invoke(counter) != 0) {
                                throw new IllegalArgumentException("请先在 SBW 中清空弹药，再更换弹匣方案");
                            }
                        }
                    }
                    attachment.getClass().getMethod("set", type, int.class).invoke(attachment, key, value);
                    dataType.getMethod("save").invoke(data);
                    if (commit && slots(stack.copy()).stream().noneMatch(s -> s.id().equals(requested) && s.selected() == value)) return List.of();
                }
                slots.add(new Slot(part.name(), part.label, current, choices));
            }
            return List.copyOf(slots);
        } catch (ReflectiveOperationException | LinkageError failure) {
            LoggerFactory.getLogger(SuperbWarfareAttachmentAdapter.class).warn("SBW attachment API unavailable", failure);
            String reason = "无法读取 SBW 配件，请检查卓越前线版本";
            if (commit) throw new IllegalArgumentException(reason, failure);
            if (requested != null) return List.of();
            throw new IllegalStateException(reason, failure);
        }
    }
}

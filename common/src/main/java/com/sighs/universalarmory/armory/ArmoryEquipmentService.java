package com.sighs.universalarmory.armory;

import com.sighs.universalarmory.block.entity.ArmoryBlockEntity;
import com.sighs.universalarmory.template.GunTemplateCodecs;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.crafting.GunSmithTableRecipe;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.util.AttachmentDataUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class ArmoryEquipmentService {
    private ArmoryEquipmentService() {
    }

    public static Result perform(ServerPlayer player, ArmoryBlockEntity armory, String action, String entryId, CompoundTag operation) {
        var result = perform(new ArmoryTransaction(player, armory), action, entryId, operation, false);
        if (!action.equals("craft") && ArmoryItemIdentity.kind(result.stack()) == ArmoryItemIdentity.Kind.GUN) {
            com.sighs.universalarmory.portable.Loadout.remapCarried(player, armory.inventoryId(), entryId, result.inventoryId(), result.stack());
        }
        return result;
    }

    public static Result portable(ServerPlayer player, ArmoryStorage storage, String action, String entryId, CompoundTag operation) {
        if (!List.of("install", "uninstall", "apply-code", "reload").contains(action) || operation.contains("Recipe")) {
            throw new IllegalArgumentException("便携武装不能制作物品");
        }
        return perform(new ArmoryTransaction(player, null, storage), action, entryId, operation, true);
    }

    private static Result perform(ArmoryTransaction transaction, String action, String entryId, CompoundTag operation, boolean portable) {
        ServerPlayer player = transaction.player();
        ItemStack result;
        BigInteger count = BigInteger.ONE;
        if (action.equals("craft")) {
            Recipe<?> recipe = recipe(player, operation.getString("Recipe"));
            int batches = operation.getInt("Batches");
            if (batches < 1 || batches > 64) {
                throw new IllegalArgumentException("单次制作批数必须为 1 至 64，可重复制作");
            }
            result = recipe.getResultItem(player.serverLevel().registryAccess()).copy();
            if (result.isEmpty() || ArmoryItemIdentity.kind(result) == ArmoryItemIdentity.Kind.OTHER) {
                throw new IllegalArgumentException("该配方不是军备配方");
            }
            count = BigInteger.valueOf(result.getCount()).multiply(BigInteger.valueOf(batches));
            result.setCount(1);
            transaction.consume(ingredients(recipe, batches));
            String code = operation.getString("Code");
            if (!code.isBlank()) {
                configure(result, code, transaction, count.longValueExact(), new HashMap<>());
            }
        } else if ((action.equals("reload") || action.equals("apply-code"))
                && ArmoryItemIdentity.isSuperbWarfareGun(transaction.storage().prototype(entryId))) {
            result = transaction.storage().withdraw(entryId, 1);
            if (action.equals("reload")) SbwProfile.refill(result, transaction, portable);
            else configure(result, operation.getString("Code"), transaction, 1, new HashMap<>());
        } else {
            result = transaction.storage().withdraw(entryId, 1);
            IGun gun = IGun.getIGunOrNull(result);
            if (gun == null) {
                throw new IllegalArgumentException(ArmoryItemIdentity.isSuperbWarfareGun(result)
                        ? "请在配件管理中选择 SBW 方案，不支持 TaCZ 操作"
                        : "库存中的目标枪械已不存在，请刷新");
            }
            if (action.equals("reload")) {
                if (portable) {
                    GunData data = gunData(result);
                    int missing = AttachmentDataUtils.getAmmoCountWithAttachment(result, data) - gun.getCurrentAmmoCount(result);
                    if (gun.useInventoryAmmo(result) || gun.useDummyAmmo(result) || missing <= 0) {
                        throw new IllegalArgumentException("无法补充或已满");
                    }
                    int supplied = com.sighs.universalarmory.portable.ArmoryAmmoSource.take(transaction.storage(), data.getAmmoId(), missing, true);
                    if (supplied == 0) throw new IllegalArgumentException("军械库没有可用弹药");
                    gun.setCurrentAmmoCount(result, gun.getCurrentAmmoCount(result) + supplied);
                } else reload(result, transaction);
            } else {
                if (gun.hasAttachmentLock(result)) {
                    throw new IllegalArgumentException("该枪械已锁定配件改装");
                }
                switch (action) {
                    case "install" -> installAttachment(result, transaction, operation, entryId);
                    case "uninstall" -> {
                        AttachmentType type = AttachmentType.valueOf(operation.getString("Slot"));
                        if (type == AttachmentType.NONE) {
                            throw new IllegalArgumentException("无效的配件槽位");
                        }
                        ItemStack removed = gun.getAttachment(result, type).copy();
                        if (removed.isEmpty()) {
                            throw new IllegalArgumentException("该槽位没有可拆卸配件");
                        }
                        gun.unloadAttachment(result, type);
                        returnToPool(removed, transaction, 1);
                    }
                    case "apply-code" -> configure(result, operation.getString("Code"), transaction, 1, new HashMap<>());
                    default -> throw new IllegalArgumentException("未知的军备操作");
                }
                returnExcessAmmo(result, transaction, 1);
            }
        }
        String key = ArmoryItemIdentity.key(result);
        String id = transaction.storage().deposit(result, count);
        transaction.commit();
        return new Result(result.copy(), id, key, count);
    }

    public static List<Recipe<?>> recipesFor(ServerPlayer player, ItemStack target) {
        Map<ResourceLocation, Recipe<?>> recipes = new LinkedHashMap<>();
        TimelessAPI.getAllRecipes().forEach(recipes::put);
        for (Recipe<?> recipe : player.serverLevel().getRecipeManager().getRecipes()) {
            if (recipe instanceof GunSmithTableRecipe || recipe.getType() == RecipeType.CRAFTING) {
                recipes.put(recipe.getId(), recipe);
            }
        }
        return recipes.values().stream().filter(recipe -> {
            ItemStack output = recipe.getResultItem(player.serverLevel().registryAccess());
            return !output.isEmpty() && ArmoryItemIdentity.kind(output) == ArmoryItemIdentity.kind(target)
                    && Objects.equals(ArmoryItemIdentity.resourceId(output), ArmoryItemIdentity.resourceId(target));
        }).sorted(java.util.Comparator.comparing(recipe -> recipe.getId().toString())).toList();
    }

    public static List<ArmoryTransaction.Requirement> ingredients(Recipe<?> recipe, int batches) {
        List<ArmoryTransaction.Requirement> result = new ArrayList<>();
        if (recipe instanceof GunSmithTableRecipe gunRecipe) {
            for (var input : gunRecipe.getInputs()) {
                result.add(new ArmoryTransaction.Requirement(input.getIngredient()::test, Math.multiplyExact((long) input.getCount(), batches)));
            }
        } else {
            recipe.getIngredients().stream().filter(ingredient -> !ingredient.isEmpty()).forEach(ingredient ->
                    result.add(new ArmoryTransaction.Requirement(ingredient::test, batches)));
        }
        return result;
    }

    private static Recipe<?> recipe(ServerPlayer player, String id) {
        ResourceLocation location = parseId(id);
        Recipe<?> recipe = TimelessAPI.getRecipe(location).orElse(null);
        if (recipe == null) {
            recipe = player.serverLevel().getRecipeManager().byKey(location).orElse(null);
        }
        if (recipe == null || !(recipe instanceof GunSmithTableRecipe) && recipe.getType() != RecipeType.CRAFTING) {
            throw new IllegalArgumentException("该军备配方不存在或不受支持");
        }
        return recipe;
    }

    private static void configure(ItemStack actual, String code, ArmoryTransaction transaction,
                                  long copies, Map<String, Long> reserved) {
        if (code.isBlank() || code.length() > 65536) throw new IllegalArgumentException("无效的改枪码长度");
        var codec = GunTemplateCodecs.armory();
        var template = codec.importCode(code, actual);
        var desired = codec.createPreviewStack(template, actual);
        if (ArmoryItemIdentity.isSuperbWarfareGun(actual)) {
            if (actual.getItem() != desired.getItem()) throw new IllegalArgumentException("SBW 改枪码型号不匹配");
            SuperbWarfareAttachmentAdapter.configure(actual, SuperbWarfareAttachmentAdapter.configuration(desired), true);
            SbwPerks.apply(actual, template.perks(), transaction, copies, transaction.portable());
            return;
        }
        IGun gun = IGun.getIGunOrNull(actual);
        IGun target = IGun.getIGunOrNull(desired);
        if (gun == null || target == null || !Objects.equals(gun.getGunId(actual), target.getGunId(desired))) {
            throw new IllegalArgumentException("改枪码与目标枪械型号不一致");
        }
        if (gun.hasAttachmentLock(actual)) {
            throw new IllegalArgumentException("该枪械已锁定配件改装");
        }
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) {
                continue;
            }
            ItemStack old = gun.getAttachment(actual, type);
            ItemStack replacement = target.getAttachment(desired, type);
            var setting = template.fittings().get(type);
            TaczFittings.adapter(actual, type, setting);
            if (Objects.equals(attachmentId(old), attachmentId(replacement))
                    && TaczFittings.virtual(old) == TaczFittings.virtual(replacement)) {
                TaczFittings.updateVariant(actual, type, old, setting);
                continue;
            }
            if (!old.isEmpty()) {
                gun.unloadAttachment(actual, type);
                returnToPool(old, transaction, copies);
            }
            if (replacement.isEmpty()) {
                continue;
            }
            ResourceLocation id = attachmentId(replacement);
            if (id == null) {
                throw new IllegalArgumentException("改枪码包含无法解析的配件");
            }
            if (!gun.allowAttachmentType(actual, type) || !gun.allowAttachment(actual, replacement)) {
                throw new IllegalArgumentException("配件与枪械不兼容：" + id);
            }
            if (TaczFittings.virtual(replacement)) {
                gun.installAttachment(actual, replacement);
                continue;
            }
            String key = String.valueOf(id);
            long used = reserved.getOrDefault(key, 0L);
            long available = ArmoryAttachmentPool.idle(transaction.storage(),
                    transaction.inventorySnapshot(), key) - used;
            if (available < copies) {
                throw new IllegalArgumentException("配件 " + id + " 没有足够的闲置份数，请先解锁或制造新份");
            }
            long poolIdle = ArmoryAttachmentPool.poolIdle(transaction.storage(),
                    transaction.inventorySnapshot(), key) - used;
            long looseNeeded = Math.max(0, copies - poolIdle);
            if (looseNeeded > 0) {
                if (!transaction.consumeLooseAttachment(key, Math.toIntExact(looseNeeded))) {
                    throw new IllegalArgumentException("配件 " + id + " 的闲置份数不足");
                }
                transaction.storage().addUnlock(key, BigInteger.valueOf(looseNeeded));
            }
            reserved.merge(key, copies, Long::sum);
            gun.installAttachment(actual, replacement);
        }
        ResourceLocation display = target.getGunDisplayId(desired);
        if (display != null) {
            gun.setGunDisplayId(actual, display);
        }
        SbwPerks.apply(actual, template.perks(), transaction, copies, transaction.portable());
        gun.setAttachmentLock(actual, target.hasAttachmentLock(desired));
        returnExcessAmmo(actual, transaction, copies);
    }

    private static void installAttachment(ItemStack target, ArmoryTransaction transaction, CompoundTag operation,
                                          String targetEntryId) {
        ResourceLocation id = parseId(operation.getString("Attachment"));
        ItemStack replacement = AttachmentItemBuilder.create().setId(id).build();
        IAttachment attachment = IAttachment.getIAttachmentOrNull(replacement);
        IGun gun = Objects.requireNonNull(IGun.getIGunOrNull(target));
        if (attachment == null || replacement.isEmpty()) {
            throw new IllegalArgumentException("无法解析目标配件");
        }
        AttachmentType type = attachment.getType(replacement);
        if (gun.hasAttachmentLock(target)) {
            throw new IllegalArgumentException("该枪械已锁定配件改装");
        }
        if (!gun.allowAttachmentType(target, type) || !gun.allowAttachment(target, replacement)) {
            throw new IllegalArgumentException("配件与枪械不兼容：" + id);
        }
        ItemStack current = gun.getAttachment(target, type);
        if (Objects.equals(attachmentId(current), id)) {
            throw new IllegalArgumentException("该槽位已经安装此配件");
        }
        String recipe = operation.getString("Recipe");
        String source = operation.getString("Source");
        if ((source.isBlank() || "auto".equals(source)) && recipe.isBlank() && TaczFittings.mark(target, type, replacement)) {
            installUnlocked(target, replacement, type, transaction, 1);
        } else if (TaczFittings.builtin(id)) {
            throw new IllegalArgumentException("该原厂件不适用于当前枪械");
        } else if (!recipe.isBlank()) {
            craftAndInstall(target, replacement, type, id, transaction, recipe);
        } else if (!source.isBlank() && !"auto".equals(source)) {
            installFromSource(target, replacement, type, id, transaction, source, targetEntryId);
        } else {
            autoInstall(target, replacement, type, id, transaction);
        }
    }

    private static void autoInstall(ItemStack target, ItemStack replacement, AttachmentType type,
                                    ResourceLocation id, ArmoryTransaction transaction) {
        String key = String.valueOf(id);
        long poolIdle = ArmoryAttachmentPool.poolIdle(transaction.storage(),
                transaction.inventorySnapshot(), key);
        if (poolIdle > 0) {
            installUnlocked(target, replacement, type, transaction, 1);
            return;
        }
        if (transaction.consumeLooseAttachment(key, 1)) {
            transaction.storage().addUnlock(key, BigInteger.ONE);
            installUnlocked(target, replacement, type, transaction, 1);
            return;
        }
        throw new IllegalArgumentException("该配件没有闲置份数，请选择占用来源或制造新份");
    }

    private static void craftAndInstall(ItemStack target, ItemStack replacement, AttachmentType type,
                                        ResourceLocation id, ArmoryTransaction transaction, String recipeId) {
        String key = String.valueOf(id);
        if (ArmoryAttachmentPool.idle(transaction.storage(), transaction.inventorySnapshot(), key) > 0) {
            throw new IllegalArgumentException("该配件已有可用份数，无需制造");
        }
        Recipe<?> recipe = recipe(transaction.player(), recipeId);
        ItemStack output = recipe.getResultItem(transaction.player().serverLevel().registryAccess());
        if (output.isEmpty() || ArmoryItemIdentity.kind(output) != ArmoryItemIdentity.Kind.ATTACHMENT
                || !Objects.equals(ArmoryItemIdentity.resourceId(output), id)) {
            throw new IllegalArgumentException("该配方不是目标配件");
        }
        List<ArmoryTransaction.Requirement> ingredients = ingredients(recipe, 1);
        if (!transaction.canConsume(ingredients)) {
            throw new IllegalArgumentException("材料不足，无法制造新份");
        }
        transaction.consume(ingredients);
        transaction.storage().addUnlock(key, BigInteger.ONE);
        installUnlocked(target, replacement, type, transaction, 1);
    }

    private static void installFromSource(ItemStack target, ItemStack replacement, AttachmentType type,
                                          ResourceLocation id, ArmoryTransaction transaction,
                                          String source, String targetEntryId) {
        String key = String.valueOf(id);
        if (source.startsWith("armory:")) {
            String sourceId = source.substring("armory:".length());
            if (sourceId.isBlank() || sourceId.equals(targetEntryId)) {
                throw new IllegalArgumentException("不能从目标枪械自身转移配件");
            }
            ItemStack sourceStack = transaction.storage().prototype(sourceId);
            if (sourceStack.isEmpty()) {
                throw new IllegalArgumentException("来源枪械已不存在，请刷新");
            }
            if (ArmoryItemIdentity.kind(sourceStack) == ArmoryItemIdentity.Kind.GUN) {
                if (transaction.storage().quantity(sourceId).compareTo(BigInteger.ONE) > 0) {
                    throw new IllegalArgumentException("来源枪械为堆叠状态，请先拆分为单件");
                }
                ArmoryAttachmentPool.Installed installed = ArmoryAttachmentPool.installed(sourceStack, key);
                if (installed == null) {
                    throw new IllegalArgumentException("来源枪械不再安装该配件");
                }
                IGun sourceGun = Objects.requireNonNull(IGun.getIGunOrNull(sourceStack));
                sourceGun.unloadAttachment(sourceStack, installed.type());
                transaction.storage().replacePrototype(sourceId, sourceStack);
                installUnlocked(target, replacement, type, transaction, 1);
                return;
            }
            if (ArmoryItemIdentity.kind(sourceStack) == ArmoryItemIdentity.Kind.ATTACHMENT
                    && key.equals(String.valueOf(ArmoryItemIdentity.resourceId(sourceStack)))
                    && transaction.storage().consume(sourceId, BigInteger.ONE)) {
                transaction.storage().addUnlock(key, BigInteger.ONE);
                installUnlocked(target, replacement, type, transaction, 1);
                return;
            }
            throw new IllegalArgumentException("来源已变化，请刷新");
        }
        if (source.startsWith("armory-item:")) {
            String sourceId = source.substring("armory-item:".length());
            ItemStack sourceStack = transaction.storage().prototype(sourceId);
            if (!sourceStack.isEmpty() && ArmoryItemIdentity.kind(sourceStack) == ArmoryItemIdentity.Kind.ATTACHMENT
                    && key.equals(String.valueOf(ArmoryItemIdentity.resourceId(sourceStack)))
                    && transaction.storage().consume(sourceId, BigInteger.ONE)) {
                transaction.storage().addUnlock(key, BigInteger.ONE);
                installUnlocked(target, replacement, type, transaction, 1);
                return;
            }
            throw new IllegalArgumentException("军械库散件来源已变化，请刷新");
        }
        if (source.startsWith("player:")) {
            int slot = parseSlot(source.substring("player:".length()));
            ItemStack sourceStack = transaction.inventory(slot);
            if (sourceStack.isEmpty()) {
                throw new IllegalArgumentException("背包来源已变化，请刷新");
            }
            if (ArmoryItemIdentity.kind(sourceStack) == ArmoryItemIdentity.Kind.GUN) {
                if (sourceStack.getCount() > 1) {
                    throw new IllegalArgumentException("来源枪械为堆叠状态，请先拆分为单件");
                }
                ArmoryAttachmentPool.Installed installed = ArmoryAttachmentPool.installed(sourceStack, key);
                if (installed == null) {
                    throw new IllegalArgumentException("来源枪械不再安装该配件");
                }
                IGun sourceGun = Objects.requireNonNull(IGun.getIGunOrNull(sourceStack));
                sourceGun.unloadAttachment(sourceStack, installed.type());
                transaction.setInventory(slot, sourceStack);
                installUnlocked(target, replacement, type, transaction, 1);
                return;
            }
            if (ArmoryItemIdentity.kind(sourceStack) == ArmoryItemIdentity.Kind.ATTACHMENT
                    && key.equals(String.valueOf(ArmoryItemIdentity.resourceId(sourceStack)))) {
                sourceStack.shrink(1);
                transaction.setInventory(slot, sourceStack);
                transaction.storage().addUnlock(key, BigInteger.ONE);
                installUnlocked(target, replacement, type, transaction, 1);
                return;
            }
            throw new IllegalArgumentException("背包来源已变化，请刷新");
        }
        if (source.startsWith("player-item:")) {
            int slot = parseSlot(source.substring("player-item:".length()));
            ItemStack sourceStack = transaction.inventory(slot);
            if (!sourceStack.isEmpty() && ArmoryItemIdentity.kind(sourceStack) == ArmoryItemIdentity.Kind.ATTACHMENT
                    && key.equals(String.valueOf(ArmoryItemIdentity.resourceId(sourceStack)))) {
                sourceStack.shrink(1);
                transaction.setInventory(slot, sourceStack);
                transaction.storage().addUnlock(key, BigInteger.ONE);
                installUnlocked(target, replacement, type, transaction, 1);
                return;
            }
            throw new IllegalArgumentException("背包散件来源已变化，请刷新");
        }
        throw new IllegalArgumentException("未知的配件来源");
    }

    private static void installUnlocked(ItemStack target, ItemStack replacement, AttachmentType type,
                                        ArmoryTransaction transaction, long copies) {
        IGun gun = Objects.requireNonNull(IGun.getIGunOrNull(target));
        ItemStack previous = gun.getAttachment(target, type).copy();
        gun.unloadAttachment(target, type);
        if (!previous.isEmpty()) {
            returnToPool(previous, transaction, copies);
        }
        gun.installAttachment(target, replacement);
    }

    private static void returnToPool(ItemStack attachment, ArmoryTransaction transaction, long copies) {
        if (TaczFittings.virtual(attachment)) return;
        ResourceLocation id = attachmentId(attachment);
        if (id != null) {
            ArmoryAttachmentPool.ensureUnlock(transaction.storage(),
                    transaction.inventorySnapshot(), String.valueOf(id), copies);
        }
    }

    private static int parseSlot(String text) {
        try {
            int slot = Integer.parseInt(text);
            if (slot < 0) {
                throw new NumberFormatException();
            }
            return slot;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("无效的背包来源");
        }
    }

    private static void reload(ItemStack stack, ArmoryTransaction transaction) {
        IGun gun = Objects.requireNonNull(IGun.getIGunOrNull(stack));
        if (gun.useDummyAmmo(stack) || gun.useInventoryAmmo(stack)) {
            throw new IllegalArgumentException("该枪械使用特殊或背包弹药，请使用对应类型的弹药补给");
        }
        GunData data = gunData(stack);
        int capacity = AttachmentDataUtils.getAmmoCountWithAttachment(stack, data);
        int missing = Math.max(0, capacity - gun.getCurrentAmmoCount(stack));
        if (missing == 0) {
            throw new IllegalArgumentException("弹匣已满");
        }
        transaction.consume(List.of(new ArmoryTransaction.Requirement(ammo -> {
            IAmmo item = IAmmo.getIAmmoOrNull(ammo);
            return item != null && data.getAmmoId().equals(item.getAmmoId(ammo));
        }, missing)));
        gun.setCurrentAmmoCount(stack, capacity);
    }

    private static void returnExcessAmmo(ItemStack stack, ArmoryTransaction transaction, long copies) {
        IGun gun = Objects.requireNonNull(IGun.getIGunOrNull(stack));
        if (gun.useDummyAmmo(stack) || gun.useInventoryAmmo(stack)) {
            return;
        }
        GunData data = gunData(stack);
        int capacity = AttachmentDataUtils.getAmmoCountWithAttachment(stack, data);
        if (capacity < 0) {
            throw new IllegalArgumentException("枪械弹匣容量数据无效");
        }
        int excess = Math.max(0, gun.getCurrentAmmoCount(stack) - capacity);
        if (excess > 0) {
            ItemStack ammo = AmmoItemBuilder.create().setId(data.getAmmoId()).setCount(1).build();
            transaction.storage().deposit(ammo, BigInteger.valueOf(excess).multiply(BigInteger.valueOf(copies)));
            gun.setCurrentAmmoCount(stack, capacity);
        }
    }

    private static GunData gunData(ItemStack stack) {
        IGun gun = Objects.requireNonNull(IGun.getIGunOrNull(stack));
        GunData data = TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).orElseThrow(() ->
                new IllegalArgumentException("枪械数据未加载")).getGunData();
        if (data == null) {
            throw new IllegalArgumentException("枪械数据未加载");
        }
        return data;
    }

    private static ResourceLocation attachmentId(ItemStack stack) {
        IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
        return attachment == null ? null : attachment.getAttachmentId(stack);
    }

    private static ResourceLocation parseId(String text) {
        ResourceLocation result = ResourceLocation.tryParse(text);
        if (result == null) {
            throw new IllegalArgumentException("无效的资源 ID");
        }
        return result;
    }

    public record Result(ItemStack stack, String inventoryId, String key, BigInteger quantity) { }
}

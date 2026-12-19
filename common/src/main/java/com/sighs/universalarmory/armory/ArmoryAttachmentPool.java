package com.sighs.universalarmory.armory;

import com.sighs.universalarmory.util.PlainText;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ArmoryAttachmentPool {
    private ArmoryAttachmentPool() {
    }

    public record SourceAttachment(String id, String slot, ItemStack stack, boolean target) {
    }

    public record Source(String location, String label, String kind, String slot, long count,
                         ItemStack stack, List<SourceAttachment> attachments) {
    }

    public record Option(String id, String type, long unlocks, long occupied, long idle, long loose,
                         int state, boolean craftable, String recipe, String reason,
                         boolean installed, List<Source> sources) {
    }

    public static ItemStack stack(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        return location == null ? ItemStack.EMPTY : AttachmentItemBuilder.create().setId(location).build();
    }

    public static long occupied(ArmoryStorage storage, List<ItemStack> inventory, String id) {
        long result = 0;
        for (ArmoryStorage.Entry entry : storage.entries()) {
            ItemStack stack = entry.prototype();
            if (ArmoryItemIdentity.kind(stack) == ArmoryItemIdentity.Kind.GUN) {
                result += installedCount(stack, id) * entry.quantity().longValue();
            }
        }
        for (ItemStack stack : inventory) {
            if (!stack.isEmpty() && ArmoryItemIdentity.kind(stack) == ArmoryItemIdentity.Kind.GUN) {
                result += installedCount(stack, id) * stack.getCount();
            }
        }
        return result;
    }

    public static long loose(ArmoryStorage storage, List<ItemStack> inventory, String id) {
        long result = 0;
        for (ArmoryStorage.Entry entry : storage.entries()) {
            ItemStack stack = entry.prototype();
            if (ArmoryItemIdentity.kind(stack) == ArmoryItemIdentity.Kind.ATTACHMENT
                    && id.equals(String.valueOf(ArmoryItemIdentity.resourceId(stack)))) {
                result += entry.quantity().longValue();
            }
        }
        for (ItemStack stack : inventory) {
            if (!stack.isEmpty() && ArmoryItemIdentity.kind(stack) == ArmoryItemIdentity.Kind.ATTACHMENT
                    && id.equals(String.valueOf(ArmoryItemIdentity.resourceId(stack)))) {
                result += stack.getCount();
            }
        }
        return result;
    }

    public static long poolIdle(ArmoryStorage storage, List<ItemStack> inventory, String id) {
        long occupied = occupied(storage, inventory, id);
        long unlocks = Math.max(storage.unlockCount(id).longValue(), occupied);
        return Math.max(0, unlocks - occupied);
    }

    public static long idle(ArmoryStorage storage, List<ItemStack> inventory, String id) {
        return poolIdle(storage, inventory, id) + loose(storage, inventory, id);
    }

    public static List<Source> sources(ArmoryStorage storage, List<ItemStack> inventory, String id, String excludeLocation) {
        List<Source> result = new ArrayList<>();
        for (ArmoryStorage.Entry entry : storage.entries()) {
            ItemStack stack = entry.prototype();
            if (ArmoryItemIdentity.kind(stack) == ArmoryItemIdentity.Kind.GUN) {
                Installed installed = installed(stack, id);
                if (installed != null) {
                    String location = "armory:" + entry.id();
                    if (!location.equals(excludeLocation)) {
                        result.add(new Source(location, "军械库 · " + PlainText.strip(stack.getHoverName().getString())
                                + " · " + shortId(entry.id()),
                                "gun", installed.type.name(), entry.quantity().longValue(), stack.copy(),
                                installedAttachments(stack, id)));
                    }
                }
            } else if (ArmoryItemIdentity.kind(stack) == ArmoryItemIdentity.Kind.ATTACHMENT
                    && id.equals(String.valueOf(ArmoryItemIdentity.resourceId(stack)))) {
                String location = "armory-item:" + entry.id();
                if (!location.equals(excludeLocation)) {
                    result.add(new Source(location, "军械库散件 · " + PlainText.strip(stack.getHoverName().getString())
                            + " · " + shortId(entry.id()), "loose", "", entry.quantity().longValue(),
                            stack.copy(), List.of(new SourceAttachment(id, "散件", stack.copy(), true))));
                }
            }
        }
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.get(slot);
            if (stack.isEmpty()) {
                continue;
            }
            if (ArmoryItemIdentity.kind(stack) == ArmoryItemIdentity.Kind.GUN) {
                Installed installed = installed(stack, id);
                if (installed != null) {
                    String location = "player:" + slot;
                    if (!location.equals(excludeLocation)) {
                        result.add(new Source(location, "背包槽位 " + (slot + 1) + " · "
                                + PlainText.strip(stack.getHoverName().getString()), "gun", installed.type.name(),
                                stack.getCount(), stack.copy(), installedAttachments(stack, id)));
                    }
                }
            } else if (ArmoryItemIdentity.kind(stack) == ArmoryItemIdentity.Kind.ATTACHMENT
                    && id.equals(String.valueOf(ArmoryItemIdentity.resourceId(stack)))) {
                String location = "player-item:" + slot;
                if (!location.equals(excludeLocation)) {
                    result.add(new Source(location, "背包槽位 " + (slot + 1) + " · 散件 · "
                            + PlainText.strip(stack.getHoverName().getString()), "loose", "", stack.getCount(),
                            stack.copy(), List.of(new SourceAttachment(id, "散件", stack.copy(), true))));
                }
            }
        }
        return List.copyOf(result);
    }

    private static List<SourceAttachment> installedAttachments(ItemStack gunStack, String targetId) {
        IGun gun = IGun.getIGunOrNull(gunStack);
        if (gun == null) {
            return List.of();
        }
        List<SourceAttachment> result = new ArrayList<>();
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) {
                continue;
            }
            ItemStack attachment = gun.getAttachment(gunStack, type);
            if (TaczFittings.virtual(attachment)) continue;
            IAttachment item = IAttachment.getIAttachmentOrNull(attachment);
            if (item == null) {
                continue;
            }
            String id = String.valueOf(item.getAttachmentId(attachment));
            if (id.isBlank() || "tacz:empty".equals(id)) {
                continue;
            }
            result.add(new SourceAttachment(id, slotLabel(type), attachment.copy(), id.equals(targetId)));
        }
        return List.copyOf(result);
    }

    public static void ensureUnlock(ArmoryStorage storage, List<ItemStack> inventory, String id, long copies) {
        if (id == null || id.isBlank() || copies <= 0) {
            return;
        }
        long occupied = occupied(storage, inventory, id);
        BigInteger needed = BigInteger.valueOf(occupied).add(BigInteger.valueOf(copies));
        BigInteger current = storage.unlockCount(id);
        if (current.compareTo(needed) < 0) {
            storage.addUnlock(id, needed.subtract(current));
        }
    }

    public static Installed installed(ItemStack gunStack, String id) {
        IGun gun = IGun.getIGunOrNull(gunStack);
        if (gun == null) {
            return null;
        }
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) {
                continue;
            }
            ItemStack attachment = gun.getAttachment(gunStack, type);
            if (TaczFittings.virtual(attachment)) continue;
            IAttachment item = IAttachment.getIAttachmentOrNull(attachment);
            if (item != null && id.equals(String.valueOf(item.getAttachmentId(attachment)))) {
                return new Installed(type, attachment.copy());
            }
        }
        return null;
    }

    public static List<Option> options(ServerPlayer player, ArmoryBlockEntityAccess access, ItemStack target,
                                       String targetEntryId, ArmoryTransaction transaction) {
        return options(player, access, target, targetEntryId, transaction, true);
    }

    public static List<Option> options(ServerPlayer player, ArmoryBlockEntityAccess access, ItemStack target,
                                       String targetEntryId, ArmoryTransaction transaction, boolean crafting) {
        List<Option> result = new ArrayList<>();
        if (ArmoryItemIdentity.kind(target) != ArmoryItemIdentity.Kind.GUN) {
            return result;
        }
        Map<ResourceLocation, Recipe<?>> recipes = crafting ? attachmentRecipes(player) : Map.of();
        List<ItemStack> inventory = transaction.inventorySnapshot();
        Set<String> seen = new LinkedHashSet<>();
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) {
                continue;
            }
            for (ItemStack candidate : TaczFittings.candidates(target, type)) {
                IAttachment attachment = IAttachment.getIAttachmentOrNull(candidate);
                if (attachment == null) {
                    continue;
                }
                String id = String.valueOf(attachment.getAttachmentId(candidate));
                if (!seen.add(id)) {
                    continue;
                }
                if (TaczFittings.virtual(candidate)) {
                    boolean installed = attachment.getAttachmentId(candidate).equals(IGun.getIGunOrNull(target).getAttachmentId(target, type));
                    result.add(new Option(id, type.name(), 0, 0, 1, 0, 5, false, "", "原厂件", installed, List.of()));
                    continue;
                }
                long occupied = occupied(access.storage(), inventory, id);
                long loose = loose(access.storage(), inventory, id);
                long unlocks = Math.max(access.storage().unlockCount(id).longValue(), occupied);
                long idle = Math.max(0, unlocks - occupied) + loose;
                Recipe<?> recipe = recipes.get(attachment.getAttachmentId(candidate));
                boolean craftable = recipe != null && transaction.canConsume(
                        ArmoryEquipmentService.ingredients(recipe, 1));
                String reason = recipe == null ? "没有可用制造配方" : craftable ? "" : "材料不足";
                int state = idle > 0 ? 5 : occupied > 0 ? (craftable ? 4 : 3) : (craftable ? 2 : 1);
                List<Source> sources = sources(access.storage(), inventory, id,
                        targetEntryId == null || targetEntryId.isBlank() ? "" : "armory:" + targetEntryId);
                boolean installed = installed(target, id) != null;
                result.add(new Option(id, attachment.getType(candidate).name(), unlocks, occupied, idle, loose,
                        state, craftable, recipe == null ? "" : recipe.getId().toString(), reason,
                        installed, sources));
            }
        }
        return List.copyOf(result);
    }

    public static ListTag serialize(List<Option> options) {
        ListTag result = new ListTag();
        for (Option option : options) {
            CompoundTag tag = new CompoundTag();
            tag.putString("Id", option.id());
            tag.putString("Type", option.type());
            tag.putLong("Unlocks", option.unlocks());
            tag.putLong("Occupied", option.occupied());
            tag.putLong("Idle", option.idle());
            tag.putLong("Loose", option.loose());
            tag.putInt("State", option.state());
            tag.putBoolean("Craftable", option.craftable());
            tag.putString("Recipe", option.recipe());
            tag.putString("Reason", option.reason());
            tag.putBoolean("Installed", option.installed());
            ListTag sources = new ListTag();
            for (Source source : option.sources()) {
                CompoundTag entry = new CompoundTag();
                entry.putString("Location", source.location());
                entry.putString("Label", source.label());
                entry.putString("Kind", source.kind());
                entry.putString("Slot", source.slot());
                entry.putLong("Count", source.count());
                entry.put("Item", source.stack().save(new CompoundTag()));
                ListTag attachments = new ListTag();
                for (SourceAttachment attachment : source.attachments()) {
                    CompoundTag attachmentTag = new CompoundTag();
                    attachmentTag.putString("Id", attachment.id());
                    attachmentTag.putString("Slot", attachment.slot());
                    attachmentTag.putBoolean("Target", attachment.target());
                    attachmentTag.put("Item", attachment.stack().save(new CompoundTag()));
                    attachments.add(attachmentTag);
                }
                entry.put("Attachments", attachments);
                sources.add(entry);
            }
            tag.put("Sources", sources);
            result.add(tag);
        }
        return result;
    }

    private static Map<ResourceLocation, Recipe<?>> attachmentRecipes(ServerPlayer player) {
        Map<ResourceLocation, Recipe<?>> result = new LinkedHashMap<>();
        TimelessAPI.getAllRecipes().forEach((id, recipe) -> putAttachmentRecipe(result, player, recipe));
        for (Recipe<?> recipe : player.serverLevel().getRecipeManager().getRecipes()) {
            putAttachmentRecipe(result, player, recipe);
        }
        return result;
    }

    private static void putAttachmentRecipe(Map<ResourceLocation, Recipe<?>> result, ServerPlayer player, Recipe<?> recipe) {
        ItemStack output = recipe.getResultItem(player.serverLevel().registryAccess());
        if (output.isEmpty() || ArmoryItemIdentity.kind(output) != ArmoryItemIdentity.Kind.ATTACHMENT) {
            return;
        }
        ResourceLocation id = ArmoryItemIdentity.resourceId(output);
        if (id != null) {
            result.putIfAbsent(id, recipe);
        }
    }

    public static long installedCount(ItemStack gunStack, String id) {
        IGun gun = IGun.getIGunOrNull(gunStack);
        if (gun == null) {
            return 0;
        }
        long result = 0;
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) {
                continue;
            }
            ItemStack attachment = gun.getAttachment(gunStack, type);
            if (TaczFittings.virtual(attachment)) continue;
            IAttachment item = IAttachment.getIAttachmentOrNull(attachment);
            if (item != null && id.equals(String.valueOf(item.getAttachmentId(attachment)))) {
                result++;
            }
        }
        return result;
    }

    public static String slotLabel(AttachmentType type) {
        return switch (type) {
            case MUZZLE -> "枪口";
            case GRIP -> "握把";
            case SCOPE -> "瞄具";
            case STOCK -> "枪托";
            case EXTENDED_MAG -> "弹匣";
            case LASER -> "激光";
            default -> type.name();
        };
    }

    private static String shortId(String id) {
        return id == null || id.length() < 8 ? "" : "#" + id.substring(0, 8);
    }

    public record Installed(AttachmentType type, ItemStack stack) {
    }

    public interface ArmoryBlockEntityAccess {
        ArmoryStorage storage();
    }
}

package com.sighs.universalarmory.template;

import com.sighs.universalarmory.armory.ArmoryItemIdentity;
import com.sighs.universalarmory.armory.SbwPerks;
import com.sighs.universalarmory.armory.SuperbWarfareAttachmentAdapter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.TreeMap;

public record ArmoryTemplateService(GunTemplateShareService tacz) implements GunTemplateShareService {
    public boolean supports(ItemStack stack) {
        return ArmoryItemIdentity.isSuperbWarfareGun(stack) || tacz.supports(stack);
    }
    public GunTemplate exportTemplate(ItemStack stack, String name) {
        if (!ArmoryItemIdentity.isSuperbWarfareGun(stack)) {
            var template = tacz.exportTemplate(stack, name);
            var state = stack.getTagElement(com.sighs.universalarmory.armory.TaczPerks.TAG);
            return state == null || !state.contains("Configuration") ? template : template.withPerks(state.getString("Configuration"));
        }
        return GunTemplate.sbw(name, ArmoryItemIdentity.resourceId(stack), SuperbWarfareAttachmentAdapter.configuration(stack), SbwPerks.export(stack));
    }
    public String exportCode(ItemStack stack, String name) { return exportCode(exportTemplate(stack, name)); }
    public String exportCode(GunTemplate template) {
        if (template.variants() == null) {
            String base = tacz.exportCode(template);
            if (template.perks() == null) return base;
            return (base.startsWith("UAT4:") ? base : "UAT3:" + base.substring(5)) + "|" + template.perks();
        }
        StringBuilder code = new StringBuilder(template.perks() == null ? "UAS1:" : "UAS2:").append(template.getGunId());
        new TreeMap<>(template.variants()).forEach((id, value) -> code.append(';').append(id).append('=').append(value));
        if (template.perks() != null) code.append('|').append(template.perks());
        return code.toString();
    }
    public GunTemplate importCode(String code) { return importCode(code, ItemStack.EMPTY); }
    public GunTemplate importCode(String code, ItemStack original) {
        String text = code.strip();
        if (text.startsWith("UAT3:") || text.startsWith("UAT4:")) {
            int split = text.indexOf('|');
            boolean extended = text.startsWith("UAT4:");
            if (text.length() > 65536 || (split < 0 ? !extended : split < 6 || text.length() - split > 1024))
                throw new IllegalArgumentException("TaCZ 模组字段错误");
            var template = split < 0 ? tacz.importCode(text) : tacz.importCode((extended ? "UAT4:" : "UAT2:")
                    + text.substring(5, split)).withPerks(text.substring(split + 1));
            createPreviewStack(template, original);
            return template;
        }
        boolean full = text.startsWith("UAS2:");
        if (!full && !text.startsWith("UAS1:")) return tacz.importCode(text);
        if (text.length() > 1024) throw new IllegalArgumentException("SBW 改枪码过长");
        String[] sections = text.substring(5).split("\\|", -1);
        if (sections.length != (full ? 2 : 1)) throw new IllegalArgumentException("SBW 模组字段错误");
        String[] fields = sections[0].split(";", -1);
        ResourceLocation id = ResourceLocation.tryParse(fields[0]);
        if (id == null || !id.getNamespace().equals("superbwarfare"))
            throw new IllegalArgumentException("无效的 SBW 改枪码");
        var slots = new TreeMap<String, Integer>();
        for (int i = 1; i < fields.length; i++) {
            String[] pair = fields[i].split("=", -1);
            if (pair.length != 2 || !pair[1].matches("[0-9]{1,9}") || slots.put(pair[0], Integer.parseInt(pair[1])) != null)
                throw new IllegalArgumentException("SBW 槽位重复或格式错误");
        }
        GunTemplate template = GunTemplate.sbw(id.toString(), id, slots, full ? sections[1] : null);
        createPreviewStack(template);
        return template;
    }
    public static ItemStack previewOn(ItemStack original, GunTemplate template) {
        if (!template.getGunId().equals(ArmoryItemIdentity.resourceId(original)) || template.variants() == null)
            throw new IllegalArgumentException("SBW 改枪码型号不匹配");
        var copy = original.copy();
        SuperbWarfareAttachmentAdapter.configure(copy, template.variants(), false);
        SbwPerks.apply(copy, template.perks(), null, 1, false);
        return copy;
    }
    public ItemStack createPreviewStack(GunTemplate template) { return createPreviewStack(template, ItemStack.EMPTY); }
    public ItemStack createPreviewStack(GunTemplate template, ItemStack original) {
        if (template.variants() == null) {
            var preview = tacz.createPreviewStack(template);
            if (!original.isEmpty() && original.getItem() == preview.getItem()
                    && template.getGunId().equals(ArmoryItemIdentity.resourceId(original))) {
                var key = com.sighs.universalarmory.armory.TaczPerks.TAG;
                var previous = original.getTagElement(key);
                if (previous != null) preview.getOrCreateTag().put(key, previous.copy());
            }
            SbwPerks.apply(preview, template.perks(), null, 1, false);
            return preview;
        }
        var item = ForgeRegistries.ITEMS.getValue(template.getGunId());
        if (item == null) throw new IllegalArgumentException("未安装 SBW 或找不到该型号");
        return previewOn(new ItemStack(item), template);
    }
}

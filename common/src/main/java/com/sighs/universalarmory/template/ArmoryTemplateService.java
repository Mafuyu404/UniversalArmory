package com.sighs.universalarmory.template;

import com.sighs.universalarmory.armory.ArmoryItemIdentity;
import com.sighs.universalarmory.armory.SuperbWarfareAttachmentAdapter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.TreeMap;

public record ArmoryTemplateService(GunTemplateShareService tacz) implements GunTemplateShareService {
    private static final String PREFIX = "UAS1:";

    public boolean supports(ItemStack stack) {
        return ArmoryItemIdentity.isSuperbWarfareGun(stack) || tacz.supports(stack);
    }

    public GunTemplate exportTemplate(ItemStack stack, String name) {
        if (!ArmoryItemIdentity.isSuperbWarfareGun(stack)) return tacz.exportTemplate(stack, name);
        return GunTemplate.sbw(name, ArmoryItemIdentity.resourceId(stack), SuperbWarfareAttachmentAdapter.configuration(stack));
    }

    public String exportCode(ItemStack stack, String name) {
        return exportCode(exportTemplate(stack, name));
    }

    public String exportCode(GunTemplate template) {
        if (template.variants() == null) return tacz.exportCode(template);
        StringBuilder code = new StringBuilder(PREFIX).append(template.getGunId());
        new TreeMap<>(template.variants()).forEach((id, value) -> code.append(';').append(id).append('=').append(value));
        return code.toString();
    }

    public GunTemplate importCode(String code) {
        String text = code.strip();
        if (!text.startsWith(PREFIX)) return tacz.importCode(text);
        if (text.length() > 512) throw new IllegalArgumentException("SBW 改枪码过长");
        String[] fields = text.substring(PREFIX.length()).split(";", -1);
        ResourceLocation id = ResourceLocation.tryParse(fields[0]);
        if (id == null || !id.getNamespace().equals("superbwarfare") || fields.length > 6)
            throw new IllegalArgumentException("无效的 SBW 改枪码");
        var slots = new TreeMap<String, Integer>();
        for (int i = 1; i < fields.length; i++) {
            String[] pair = fields[i].split("=", -1);
            if (pair.length != 2 || !pair[1].matches("[0-9]{1,9}") || slots.put(pair[0], Integer.parseInt(pair[1])) != null)
                throw new IllegalArgumentException("SBW 槽位重复或格式错误");
        }
        GunTemplate template = GunTemplate.sbw(id.toString(), id, slots);
        createPreviewStack(template);
        return template;
    }

    public ItemStack createPreviewStack(GunTemplate template) {
        if (template.variants() == null) return tacz.createPreviewStack(template);
        var item = ForgeRegistries.ITEMS.getValue(template.getGunId());
        if (item == null) throw new IllegalArgumentException("未安装 SBW 或找不到该型号");
        ItemStack stack = new ItemStack(item);
        SuperbWarfareAttachmentAdapter.configure(stack, template.variants(), false);
        return stack;
    }
}

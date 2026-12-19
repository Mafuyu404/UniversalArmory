package com.sighs.universalarmory.template;

import com.sighs.universalarmory.armory.TaczFittings;
import com.tacz.guns.api.item.attachment.AttachmentType;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

public final class GunTemplate {
    private final String templateName;
    private final ResourceLocation gunId;
    @Nullable
    private final ResourceLocation displayId;
    private final boolean attachmentLocked;
    private final Map<AttachmentType, ResourceLocation> attachments;

    public GunTemplate(@NotNull String templateName,
                       @NotNull ResourceLocation gunId,
                       @Nullable ResourceLocation displayId,
                       boolean attachmentLocked,
                       @NotNull Map<AttachmentType, ResourceLocation> attachments) {
        this(templateName, gunId, displayId, attachmentLocked, attachments, null);
    }

    private final Map<String, Integer> variants;

    private Map<AttachmentType, TaczFittings.Setting> fittings = Map.of();
    public Map<AttachmentType, TaczFittings.Setting> fittings() { return fittings; }
    GunTemplate withFittings(Map<AttachmentType, TaczFittings.Setting> settings) {
        fittings = Map.copyOf(settings);
        return this;
    }

    private String perks;
    public String perks() { return perks; }
    GunTemplate withPerks(String code) {
        var copy = new GunTemplate(templateName, gunId, displayId, attachmentLocked, attachments, variants);
        copy.fittings = fittings;
        copy.perks = code;
        return copy;
    }

    static GunTemplate sbw(String name, ResourceLocation gunId, Map<String, Integer> variants, String perks) {
        var template = new GunTemplate(name, gunId, null, false, Map.of(), Map.copyOf(variants));
        template.perks = perks;
        return template;
    }

    @Nullable Map<String, Integer> variants() { return variants; }

    GunTemplate(String templateName, ResourceLocation gunId, ResourceLocation displayId,
                boolean attachmentLocked, Map<AttachmentType, ResourceLocation> attachments, Map<String, Integer> variants) {
        this.variants = variants;
        this.templateName = normalizeTemplateName(templateName);
        this.gunId = Objects.requireNonNull(gunId, "gunId");
        this.displayId = displayId;
        this.attachmentLocked = attachmentLocked;

        EnumMap<AttachmentType, ResourceLocation> normalizedAttachments = new EnumMap<>(AttachmentType.class);
        for (Map.Entry<AttachmentType, ResourceLocation> entry : attachments.entrySet()) {
            AttachmentType type = Objects.requireNonNull(entry.getKey(), "attachmentType");
            ResourceLocation attachmentId = Objects.requireNonNull(entry.getValue(), "attachmentId");
            if (type == AttachmentType.NONE) {
                continue;
            }
            normalizedAttachments.put(type, attachmentId);
        }
        this.attachments = Collections.unmodifiableMap(normalizedAttachments);
    }

    @NotNull
    public String getTemplateName() {
        return templateName;
    }

    @NotNull
    public ResourceLocation getGunId() {
        return gunId;
    }

    @Nullable
    public ResourceLocation getDisplayId() {
        return displayId;
    }

    public boolean isAttachmentLocked() {
        return attachmentLocked;
    }

    @NotNull
    public Map<AttachmentType, ResourceLocation> getAttachments() {
        return attachments;
    }

    private static String normalizeTemplateName(@NotNull String templateName) {
        String normalized = templateName.trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Template name must not be blank");
        }
        return normalized;
    }
}

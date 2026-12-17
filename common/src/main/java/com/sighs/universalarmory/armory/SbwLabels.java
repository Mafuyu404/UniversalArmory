package com.sighs.universalarmory.armory;

import net.minecraft.network.chat.Component;
import java.util.Locale;

public final class SbwLabels {
    private SbwLabels() {}

    public static String gunType(String id) {
        return translated("superbwarfare.gun_type." + id.toLowerCase(Locale.ROOT), id);
    }

    public static String attachmentType(String id, String apiName) {
        return translated("superbwarfare.attachment_type." + id.toLowerCase(Locale.ROOT), apiName);
    }

    private static String translated(String key, String fallback) {
        var text = Component.translatable(key).getString();
        if (!text.equals(key)) return text;
        return humanize(fallback);
    }

    private static String humanize(String value) {
        if (value == null || value.isBlank()) return "Unknown";
        String normalized = value.replaceAll("([a-z])([A-Z])", "$1 $2")
                .replace('_', ' ').replace('-', ' ').strip().toLowerCase(Locale.ROOT);
        return normalized.isEmpty() ? "Unknown" : Character.toUpperCase(normalized.charAt(0)) + normalized.substring(1);
    }
}

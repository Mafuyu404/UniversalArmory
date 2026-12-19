package com.sighs.universalarmory.gui;

import com.tacz.guns.api.modifier.ParameterizedCache;
import com.tacz.guns.api.modifier.ParameterizedCachePair;
import com.tacz.guns.resource.modifier.AttachmentCacheProperty;
import com.tacz.guns.resource.modifier.custom.AdsModifier;
import com.tacz.guns.resource.modifier.custom.RecoilModifier;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.util.AttachmentDataUtils;
import net.minecraft.world.item.ItemStack;

import java.util.EnumMap;

final class WorkspaceStats {
    enum Metric {
        PITCH("垂直后坐力", 5, true), YAW("水平后坐力", 5, true),
        ADS("瞄准时间", 1, true), WEIGHT("重量", 15, true),
        DAMAGE("伤害", 100, false), CAPACITY("容量", 60, false), RPM("射速", 1200, false),
        SPREAD("散布", 5, true), ZOOM("倍率", 8, false);

        final String label;
        final double scale;
        final boolean lowerBetter;

        Metric(String label, double scale, boolean lowerBetter) {
            this.label = label;
            this.scale = scale;
            this.lowerBetter = lowerBetter;
        }
    }

    private final EnumMap<Metric, Double> values = new EnumMap<>(Metric.class);

    WorkspaceStats(ItemStack stack, GunData data) {
        if (data == null) {
            var profile = com.sighs.universalarmory.armory.SbwProfile.read(stack);
            if (profile.stats().isEmpty()) return;
            for (Metric metric : Metric.values()) {
                String key = switch (metric) {
                    case CAPACITY -> "MAGAZINE";
                    case PITCH -> "RECOIL_Y";
                    case YAW -> "RECOIL_X";
                    case ZOOM -> "DEFAULT_ZOOM";
                    default -> metric.name();
                };
                if (profile.stats().containsKey(key)) values.put(metric, profile.stats().get(key));
            }
            return;
        }
        AttachmentCacheProperty cache = new AttachmentCacheProperty();
        cache.eval(stack, data);
        ParameterizedCachePair<Float, Float> recoil = cache.getCache(RecoilModifier.ID);
        if (recoil != null) {
            values.put(Metric.PITCH, evaluated(recoil.left()));
            values.put(Metric.YAW, evaluated(recoil.right()));
        }
        Number ads = cache.getCache(AdsModifier.ID);
        values.put(Metric.ADS, ads == null ? (double) data.getAimTime() : ads.doubleValue());
        values.put(Metric.WEIGHT, AttachmentDataUtils.getWightWithAttachment(stack, data));
        values.put(Metric.DAMAGE, AttachmentDataUtils.getDamageWithAttachment(stack, data));
        values.put(Metric.CAPACITY, (double) AttachmentDataUtils.getAmmoCountWithAttachment(stack, data));
        values.put(Metric.RPM, (double) data.getRoundsPerMinute());
        if (com.sighs.universalarmory.armory.TaczPerks.installed(stack)) {
            com.sighs.universalarmory.armory.PerkRuntime.modify(stack, cache);
            var damage = cache.getCache(com.tacz.guns.api.GunProperties.DAMAGE);
            if (damage != null && !damage.isEmpty()) values.put(Metric.DAMAGE, (double)damage.getFirst().getDamage());
            var rpm = cache.getCache(com.tacz.guns.api.GunProperties.ROUNDS_PER_MINUTE);
            if (rpm != null) values.put(Metric.RPM, rpm.doubleValue());
        }
    }

    private static double evaluated(ParameterizedCache<Float> value) {
        return value.eval(value.getDefaultValue());
    }

    double get(Metric metric) {
        return values.getOrDefault(metric, Double.NaN);
    }

    double change(WorkspaceStats from, Metric metric) {
        return Math.round((get(metric) - from.get(metric)) * 1000) / 1000.0;
    }
}

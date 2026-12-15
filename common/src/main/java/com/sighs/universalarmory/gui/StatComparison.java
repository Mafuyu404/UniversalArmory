package com.sighs.universalarmory.gui;

import com.sighs.universalarmory.armory.ArmoryEntry;
import net.minecraft.world.item.ItemStack;
import java.util.ArrayList;
import java.util.List;

public record StatComparison(String label, double value, double change, boolean improved, int percent) {
    public static List<StatComparison> between(ArmoryEntry entry, ItemStack preview) {
        var data = entry.gunData();
        var original = new WorkspaceStats(entry.stack(), data);
        var current = new WorkspaceStats(preview, data);
        List<StatComparison> result = new ArrayList<>();
        for (var key : WorkspaceStats.Metric.values()) {
            double value = current.get(key), change = current.change(original, key);
            if (!Double.isFinite(value)) continue;
            result.add(new StatComparison(key.label, value, change, change < 0 == key.lowerBetter,
                    (int)Math.min(100, Math.max(0, value * 100 / key.scale))));
        }
        return result;
    }
}

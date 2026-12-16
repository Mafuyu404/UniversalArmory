package com.sighs.universalarmory.armory;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

public record PreviewHand(Player player, ItemStack stack) {
    private static final ThreadLocal<PreviewHand> CURRENT = new ThreadLocal<>();

    public static ItemStack get(Player player) {
        var preview = CURRENT.get();
        return preview != null && preview.player == player ? preview.stack : null;
    }

    public void render(Runnable draw) {
        var previous = CURRENT.get();
        CURRENT.set(this);
        try {
            draw.run();
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }
}

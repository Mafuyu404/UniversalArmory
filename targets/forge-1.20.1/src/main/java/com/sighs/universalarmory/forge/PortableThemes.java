package com.sighs.universalarmory.forge;

import net.minecraftforge.common.ForgeConfigSpec;

final class PortableThemes {
    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();
    static final ForgeConfigSpec.IntValue PANEL = BUILDER.defineInRange("portablePanel", 0, 0, 2);
    static final ForgeConfigSpec.IntValue HUD = BUILDER.defineInRange("portableHud", 1, 0, 2);
    static final ForgeConfigSpec SPEC = BUILDER.build();
    private PortableThemes() { }
}

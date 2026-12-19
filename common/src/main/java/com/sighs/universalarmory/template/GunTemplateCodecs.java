package com.sighs.universalarmory.template;

public final class GunTemplateCodecs {
    private static final ArmoryTemplateService SHARE_SERVICE = new ArmoryTemplateService(new NbtGunTemplateShareService());

    public static ArmoryTemplateService armory() { return SHARE_SERVICE; }

    private GunTemplateCodecs() {
    }

    public static GunTemplateShareService share() {
        return SHARE_SERVICE;
    }
}

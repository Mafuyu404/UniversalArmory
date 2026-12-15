package com.sighs.universalarmory.forge;

import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.registry.ApricityUIRegistry;
import com.sighs.universalarmory.Universalarmory;
import com.sighs.universalarmory.apricity.element.GunShowElement;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = Universalarmory.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ForgeArmoryClient {
    private ForgeArmoryClient() {
    }

    @SubscribeEvent
    public static void keys(net.minecraftforge.client.event.RegisterKeyMappingsEvent event) {
        for (var key : com.sighs.universalarmory.portable.client.PortableClient.KEYS) event.register(key);
    }

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            com.sighs.universalarmory.portable.client.PortableClient.panelTheme = PortableThemes.PANEL.get();
            com.sighs.universalarmory.portable.client.PortableClient.hudTheme = PortableThemes.HUD.get();
            com.sighs.universalarmory.portable.client.PortableClient.saveThemes = (panel, hud) -> {
                PortableThemes.PANEL.set(panel);
                PortableThemes.HUD.set(hud);
                PortableThemes.SPEC.save();
            };
            ApricityUIRegistry.scanPackage("com.sighs.universalarmory.apricity.element");
            Element.register("gunshow", (document, tagName) -> new GunShowElement(document));
        });
    }
}

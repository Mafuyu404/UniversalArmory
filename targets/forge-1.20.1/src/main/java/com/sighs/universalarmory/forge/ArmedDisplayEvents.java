package com.sighs.universalarmory.forge;

import com.sighs.universalarmory.Universalarmory;
import com.sighs.universalarmory.portable.client.ArmedDisplay;
import com.sighs.universalarmory.portable.client.PortableClient;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = Universalarmory.MODID, value = Dist.CLIENT)
public final class ArmedDisplayEvents {
    private ArmedDisplayEvents() { }

    @SubscribeEvent public static void frame(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        PortableClient.tick();
        ArmedDisplay.update();
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void view(net.minecraftforge.client.event.ViewportEvent.ComputeFov event) {
        com.sighs.universalarmory.armory.PerkView.update(event);
    }
    @SubscribeEvent public static void disconnected(ClientPlayerNetworkEvent.LoggingOut event) {
        com.sighs.universalarmory.armory.PerkView.reset();
        com.sighs.universalarmory.armory.PerkRules.disconnect();
        PortableClient.reset();
        ArmedDisplay.close();
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void suppress(RenderGuiOverlayEvent.Pre event) {
        if (!PortableClient.active()) return;
        var id = event.getOverlay().id().toString();
        if (id.equals(VanillaGuiOverlay.HOTBAR.id().toString()) || id.equals(VanillaGuiOverlay.ITEM_NAME.id().toString())
                || id.equals("tacz:tac_interact_key_overlay")
                || PortableClient.showGunStatusHud && (id.equals("tacz:tac_heat_bar") || id.equals("tacz:tac_gun_hud_overlay"))) event.setCanceled(true);
    }
}

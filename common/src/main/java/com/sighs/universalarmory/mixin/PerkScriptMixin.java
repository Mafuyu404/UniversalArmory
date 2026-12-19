package com.sighs.universalarmory.mixin;

import com.sighs.universalarmory.armory.ReloadGuards;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.atsuishio.superbwarfare.perk.js.JsPerk", remap = false)
abstract class PerkScriptMixin {
    @Inject(method = "loadScriptSource", at = @At("RETURN"), cancellable = true, require = 0)
    private void ua$reloadGuards(ResourceLocation id, CallbackInfoReturnable<String> result) {
        if (!id.getNamespace().equals("superbwarfare") || !id.getPath().startsWith("scripts/perks/")) return;
        var source = result.getReturnValue();
        var normalized = ReloadGuards.normalize(source);
        if (normalized != source) result.setReturnValue(normalized);
    }
}

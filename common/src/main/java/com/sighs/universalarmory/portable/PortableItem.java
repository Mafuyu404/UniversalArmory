package com.sighs.universalarmory.portable;

import com.sighs.universalarmory.block.entity.ArmoryBlockEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;

public final class PortableItem extends Item {
    public PortableItem() { super(new Properties().stacksTo(1)); }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        if (context.getPlayer() instanceof ServerPlayer player) {
            ArmoryBlockEntity target = player.isShiftKeyDown() && context.getLevel().getBlockEntity(context.getClickedPos()) instanceof ArmoryBlockEntity a ? a : null;
            PortableService.open(player, stack, target);
        }
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack device = player.getItemInHand(hand);
        if (player instanceof ServerPlayer server) PortableService.open(server, device, null);
        return InteractionResultHolder.sidedSuccess(device, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> lines, TooltipFlag flag) {
        var tag = stack.getTag();
        lines.add(Component.translatable("portable.link", tag == null || !tag.contains("Link") ? "—" : tag.getString("Link"), tag == null ? 0 : tag.getInt("Rows")));
        lines.add(Component.translatable("portable.tip", Component.keybind("key.universalarmory.mode")));
    }
}

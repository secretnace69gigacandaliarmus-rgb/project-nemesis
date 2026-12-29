package com.projectnemesis.customization;

import com.projectnemesis.rival.Rivals;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

/** Calls a Nemesis into the world. He joins like a player and hunts whoever has called him. */
public class SummonItem extends Item {
    public SummonItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!(context.getLevel() instanceof ServerLevel level) || !(context.getPlayer() instanceof ServerPlayer player)) {
            return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
        }
        BlockPos clicked = context.getClickedPos();
        boolean inside = level.getBlockState(clicked).getCollisionShape(level, clicked).isEmpty();
        BlockPos spot = inside ? clicked : clicked.relative(context.getClickedFace());
        if (Rivals.get(level.getServer()).summon(level, Vec3.atBottomCenterOf(spot), player) == null) {
            player.displayClientMessage(Component.translatable("message.projectnemesis.too_many").withStyle(ChatFormatting.RED), true);
            return InteractionResult.FAIL;
        }
        if (!player.getAbilities().instabuild) {
            context.getItemInHand().shrink(1);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.projectnemesis.nemesis_spawn_egg.tooltip").withStyle(ChatFormatting.GRAY));
    }
}

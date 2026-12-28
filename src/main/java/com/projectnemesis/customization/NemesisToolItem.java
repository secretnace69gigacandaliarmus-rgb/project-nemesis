package com.projectnemesis.customization;

import com.projectnemesis.entity.NemesisEntity;
import com.projectnemesis.networking.ModNetwork;
import com.projectnemesis.networking.OpenEditorPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/** Right-click a Nemesis with it to open his editor. */
public class NemesisToolItem extends Item {
    public NemesisToolItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!(target instanceof NemesisEntity nemesis)) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            if (nemesis.canBeEditedBy(player)) {
                ModNetwork.sendToPlayer(serverPlayer, new OpenEditorPacket(nemesis.getId()));
            } else {
                player.displayClientMessage(Component.translatable("message.projectnemesis.not_allowed").withStyle(ChatFormatting.RED), true);
            }
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.projectnemesis.nemesis_tool.tooltip").withStyle(ChatFormatting.GRAY));
    }
}

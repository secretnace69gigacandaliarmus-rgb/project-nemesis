package com.projectnemesis.customization;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.networking.ModNetwork;
import com.projectnemesis.networking.OpenEditorPacket;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Right-click a Nemesis with it to open his editor, or click into the air to open the editor of the nearest one. Clicked
 * on a mob, it sets him on this mob.
 */
public class NemesisToolItem extends Item {
    public NemesisToolItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (player instanceof ServerPlayer serverPlayer) {
            if (!GearMenu.mayEdit(player)) {
                refuse(player);
            } else if (target instanceof NemesisPlayer nemesis) {
                ModNetwork.sendToPlayer(serverPlayer, OpenEditorPacket.of(nemesis.rival(), serverPlayer.server));
            } else {
                setOn(serverPlayer, target);
            }
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }

    private static void setOn(ServerPlayer player, LivingEntity target) {
        Rival rival = nearest(player);
        if (rival == null) {
            player.displayClientMessage(Component.translatable("message.projectnemesis.nobody").withStyle(ChatFormatting.RED), true);
            return;
        }
        rival.hunt(target);
        Rivals.get(player.server).setDirty();
        player.displayClientMessage(Component.translatable("message.projectnemesis.set_on", Rivals.displayName(rival), target.getDisplayName())
                .withStyle(ChatFormatting.GREEN), true);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer serverPlayer) {
            Rival rival = nearest(serverPlayer);
            if (!GearMenu.mayEdit(player)) {
                refuse(player);
            } else if (rival == null) {
                player.displayClientMessage(Component.translatable("message.projectnemesis.nobody").withStyle(ChatFormatting.RED), true);
            } else {
                ModNetwork.sendToPlayer(serverPlayer, OpenEditorPacket.of(rival, serverPlayer.server));
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    /** The one who is closest, or anyone if none of them is in the game right now. */
    @Nullable
    private static Rival nearest(ServerPlayer player) {
        Rivals rivals = Rivals.get(player.server);
        Rival best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Rival rival : rivals.all()) {
            NemesisPlayer body = rivals.body(rival);
            double distance = rival.state() == Rival.State.DISMISSED ? 1.0E30 : body == null ? 1.0E20
                    : body.level() == player.level() ? body.distanceToSqr(player) : 1.0E15;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = rival;
            }
        }
        return best;
    }

    private static void refuse(Player player) {
        player.displayClientMessage(Component.translatable("message.projectnemesis.not_allowed").withStyle(ChatFormatting.RED), true);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.projectnemesis.nemesis_tool.tooltip").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.projectnemesis.nemesis_tool.tooltip2").withStyle(ChatFormatting.GRAY));
    }
}

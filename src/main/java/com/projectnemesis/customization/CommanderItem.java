package com.projectnemesis.customization;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.networking.CommanderPacket;
import com.projectnemesis.networking.ModNetwork;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Order;
import com.projectnemesis.squad.Squad;
import com.projectnemesis.squad.Squads;
import com.projectnemesis.squad.Treasure;
import com.projectnemesis.squad.Treasures;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/**
 * The tool for teams, orders and games. Everything can be done in its screen. The most important things also work with a
 * click: a mob is attacked, a player gets bodyguards or is hunted, a Nemesis is switched off or on, a block becomes a
 * treasure. Which Nemesis are meant is chosen in the screen.
 */
public class CommanderItem extends Item {
    private static final String GROUP = "Group";

    public CommanderItem(Properties properties) {
        super(properties);
    }

    /** Orders are for builders and admins, unless the settings allow them to everybody. */
    public static boolean mayCommand(Player player) {
        return GearMenu.mayEdit(player) || NemesisConfig.TOOL_FOR_EVERYONE.get();
    }

    public static void refuse(Player player) {
        player.displayClientMessage(Component.translatable("message.projectnemesis.not_allowed").withStyle(ChatFormatting.RED), true);
    }

    // ------------------------------------------------------------------ Who is meant

    private static ItemStack held(Player player) {
        return player.getMainHandItem().getItem() instanceof CommanderItem ? player.getMainHandItem()
                : player.getOffhandItem().getItem() instanceof CommanderItem ? player.getOffhandItem() : ItemStack.EMPTY;
    }

    public static Group groupOf(ItemStack stack) {
        return stack.getTag() == null ? Group.ALL : Group.read(stack.getTag().getString(GROUP));
    }

    public static Group groupOf(Player player) {
        return groupOf(held(player));
    }

    public static void choose(ServerPlayer player, Group group) {
        ItemStack stack = held(player);
        if (!stack.isEmpty()) {
            stack.getOrCreateTag().putString(GROUP, group.write());
        }
    }

    /** The name of a group, for messages. A team that does not exist anymore means everybody. */
    public static Component name(Squads squads, Group group) {
        Squad squad = group.kind() == Group.Kind.SQUAD ? squads.byId(group.squad()) : null;
        if (squad != null) {
            return squad.displayName();
        }
        Rival rival = group.kind() == Group.Kind.ONE && group.rival() != null ? squads.rivals().byId(group.rival()) : null;
        return rival != null ? com.projectnemesis.rival.Rivals.displayName(rival) : Component.translatable("gui.projectnemesis.commander.everybody");
    }

    private static Group valid(Squads squads, Group group) {
        boolean exists = group.kind() == Group.Kind.ALL || group.kind() == Group.Kind.SQUAD && squads.byId(group.squad()) != null
                || group.kind() == Group.Kind.ONE && squads.rivals().byId(group.rival()) != null;
        return exists ? group : Group.ALL;
    }

    // ------------------------------------------------------------------ Clicks

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer serverPlayer) {
            if (mayCommand(player)) {
                ModNetwork.sendToPlayer(serverPlayer, CommanderPacket.open(serverPlayer, valid(Squads.get(serverPlayer.server), groupOf(stack))));
            } else {
                refuse(player);
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (player instanceof ServerPlayer serverPlayer) {
            if (!mayCommand(player)) {
                refuse(player);
                return InteractionResult.CONSUME;
            }
            Squads squads = Squads.get(serverPlayer.server);
            Group group = valid(squads, groupOf(stack));
            if (target instanceof NemesisPlayer nemesis) {
                if (player.isShiftKeyDown()) {
                    boolean awake = !squads.awake(nemesis.rival());
                    squads.wake(Group.of(nemesis.rival()), awake);
                    say(player, awake ? "message.projectnemesis.woken" : "message.projectnemesis.sleeps", com.projectnemesis.rival.Rivals.displayName(nemesis.rival()));
                } else {
                    ModNetwork.sendToPlayer(serverPlayer, CommanderPacket.open(serverPlayer, Group.of(nemesis.rival())));
                }
            } else if (squads.rivals().all().isEmpty()) {
                player.displayClientMessage(Component.translatable("message.projectnemesis.nobody").withStyle(ChatFormatting.RED), true);
            } else {
                Duty duty = !(target instanceof Player) ? Duty.ATTACK : player.isShiftKeyDown() ? Duty.HUNT : Duty.GUARD;
                Order order = Order.about(duty, target);
                squads.command(group, order);
                say(player, "message.projectnemesis.ordered", name(squads, group), order.describe());
            }
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }

    /** Sneaking and clicking on a block makes it a treasure, or an ordinary block again. */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !player.isShiftKeyDown()) {
            return InteractionResult.PASS;
        }
        if (context.getLevel() instanceof ServerLevel level && player instanceof ServerPlayer serverPlayer) {
            if (!mayCommand(player)) {
                refuse(player);
                return InteractionResult.CONSUME;
            }
            Squads squads = Squads.get(level.getServer());
            Treasures treasures = squads.treasures();
            BlockPos pos = context.getClickedPos();
            Treasure there = treasures.at(level, pos);
            if (there != null) {
                treasures.unmark(there);
                say(player, "message.projectnemesis.treasure.unmarked");
                return InteractionResult.CONSUME;
            }
            Component objection = treasures.objection(level, pos);
            if (objection != null) {
                player.displayClientMessage(objection.copy().withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }
            Group group = valid(squads, groupOf(context.getItemInHand()));
            Squad squad = group.kind() == Group.Kind.SQUAD ? squads.byId(group.squad()) : null;
            Treasure treasure = treasures.mark(level, pos, serverPlayer, squad);
            say(player, squad == null ? "message.projectnemesis.treasure.marked" : "message.projectnemesis.treasure.marked_for", treasure.name(), squad == null ? "" : squad.displayName());
        }
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
    }

    private static void say(Player player, String key, Object... args) {
        MutableComponent text = Component.translatable(key, args);
        player.displayClientMessage(text.withStyle(ChatFormatting.GREEN), true);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        for (String line : new String[]{"open", "mob", "player", "nemesis", "treasure"}) {
            tooltip.add(Component.translatable("item.projectnemesis.commander.tooltip." + line).withStyle(ChatFormatting.GRAY));
        }
    }
}

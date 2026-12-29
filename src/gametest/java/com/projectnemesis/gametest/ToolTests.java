package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.customization.CommanderItem;
import com.projectnemesis.networking.CommandPacket;
import com.projectnemesis.registry.ModItems;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Loadout;
import com.projectnemesis.squad.Match;
import com.projectnemesis.squad.Overview;
import com.projectnemesis.squad.Squad;
import com.projectnemesis.squad.Squads;
import com.projectnemesis.squad.Treasure;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.function.Consumer;

/** The commander tool: its clicks, the buttons of its screen, and the commands for the same things. */
@GameTestHolder(ProjectNemesis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ToolTests {
    private ToolTests() {
    }

    private static ItemStack hold(ServerPlayer player) {
        ItemStack tool = new ItemStack(ModItems.COMMANDER.get());
        player.setItemInHand(InteractionHand.MAIN_HAND, tool);
        return player.getItemInHand(InteractionHand.MAIN_HAND);
    }

    private static void click(ServerPlayer player, Entity target) {
        player.interactOn(target, InteractionHand.MAIN_HAND);
    }

    private static void press(ServerPlayer player, CommandPacket.Action action, Consumer<CompoundTag> data) {
        CompoundTag tag = new CompoundTag();
        data.accept(tag);
        new CommandPacket(action, tag).carryOut(player);
    }

    @GameTest(template = Arena.TEMPLATE, batch = "tool_clicks")
    public static void clicksGiveOrders(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = arena.player(12, 12, GameType.CREATIVE);
        ServerPlayer friend = arena.player(14, 12, GameType.SURVIVAL);
        NemesisPlayer nemesis = arena.nemesis(10, 12);
        Mob zombie = arena.spawn(EntityType.ZOMBIE, 12, 14);
        Squads squads = SquadTests.squads(arena);
        ItemStack tool = hold(player);

        click(player, zombie);
        arena.check(squads.orderOf(nemesis.rival()).duty() == Duty.ATTACK && squads.orderOf(nemesis.rival()).isAbout(zombie.getUUID()), "He does not attack the zombie");
        click(player, friend);
        arena.check(squads.orderOf(nemesis.rival()).duty() == Duty.GUARD && squads.orderOf(nemesis.rival()).isAbout(friend.getUUID()), "He does not guard the friend");
        player.setShiftKeyDown(true);
        click(player, friend);
        arena.check(squads.orderOf(nemesis.rival()).duty() == Duty.HUNT && squads.orderOf(nemesis.rival()).isAbout(friend.getUUID()), "He does not hunt the friend");
        click(player, nemesis);
        arena.check(!squads.awake(nemesis.rival()), "He is not off");
        click(player, nemesis);
        arena.check(squads.awake(nemesis.rival()), "He is not on again");

        BlockPos pos = helper.absolutePos(new BlockPos(16, Arena.FLOOR, 16));
        arena.level.setBlockAndUpdate(pos, Blocks.EMERALD_BLOCK.defaultBlockState());
        UseOnContext onBlock = new UseOnContext(player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
        tool.useOn(onBlock);
        arena.check(squads.treasures().at(arena.level, pos) != null, "The block is no treasure");
        tool.useOn(onBlock);
        arena.check(squads.treasures().at(arena.level, pos) == null && arena.level.getBlockState(pos).is(Blocks.EMERALD_BLOCK), "It is still a treasure, or the block is gone");
        player.setShiftKeyDown(false);
        tool.useOn(onBlock);
        arena.check(squads.treasures().all().isEmpty(), "Without sneaking a click on a block opens the screen");

        // Only the chosen team gets the order
        Squad team = squads.create();
        CommanderItem.choose(player, Group.of(team));
        arena.check(CommanderItem.groupOf(player).equals(Group.of(team)), "The tool has forgotten whom it is for");
        click(player, zombie);
        arena.check(team.order().duty() == Duty.ATTACK && squads.orderOf(nemesis.rival()).duty() == Duty.HUNT, "The order went to the wrong ones");
        helper.succeed();
    }

    @GameTest(template = Arena.TEMPLATE, batch = "tool_rights")
    public static void notEverybodyMayGiveOrders(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = arena.player(12, 12, GameType.SURVIVAL);
        NemesisPlayer nemesis = arena.nemesis(10, 12);
        Mob zombie = arena.spawn(EntityType.ZOMBIE, 12, 14);
        Squads squads = SquadTests.squads(arena);
        hold(player);
        click(player, zombie);
        press(player, CommandPacket.Action.NEW_TEAM, tag -> { });
        press(player, CommandPacket.Action.SEND_AWAY, tag -> tag.putUUID("Nemesis", nemesis.rival().id()));
        arena.check(squads.orderOf(nemesis.rival()).duty() == Duty.HUNT && squads.all().isEmpty() && !nemesis.isRemoved(), "A player in survival mode can give orders");
        NemesisConfig.TOOL_FOR_EVERYONE.set(true);
        click(player, zombie);
        press(player, CommandPacket.Action.NEW_TEAM, tag -> { });
        arena.check(squads.orderOf(nemesis.rival()).duty() == Duty.ATTACK && squads.all().size() == 1, "The setting has no effect: " + squads.orderOf(nemesis.rival())
                + ", " + squads.all().size() + " teams, he holds " + player.getMainHandItem() + ", the zombie is " + (zombie.isAlive() ? "alive" : "dead"));
        helper.succeed();
    }

    /** Every button of the screen, in the order in which somebody might press them. */
    @GameTest(template = Arena.TEMPLATE, batch = "tool_buttons", timeoutTicks = 200)
    public static void everyButtonDoesWhatItSays(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = arena.player(12, 12, GameType.CREATIVE);
        ServerPlayer friend = arena.player(14, 12, GameType.SURVIVAL);
        Squads squads = SquadTests.squads(arena);
        Rivals rivals = squads.rivals();
        hold(player);
        press(player, CommandPacket.Action.OPEN, tag -> { });
        press(player, CommandPacket.Action.NEW_TEAM, tag -> { });
        press(player, CommandPacket.Action.NEW_TEAM, tag -> { });
        arena.check(squads.all().size() == 2, "There are no two teams");
        Squad red = squads.all().get(0);
        Squad blue = squads.all().get(1);
        press(player, CommandPacket.Action.SUMMON, tag -> tag.putInt("Team", red.id()));
        press(player, CommandPacket.Action.SUMMON, tag -> { });
        arena.check(rivals.bodies().size() == 2 && rivals.all().get(0).squad() == red.id() && rivals.all().get(1).squad() == 0, "They did not come, or are in the wrong team");
        press(player, CommandPacket.Action.JOIN, tag -> {
            tag.putUUID("Nemesis", rivals.all().get(1).id());
            tag.putInt("Team", blue.id());
        });
        press(player, CommandPacket.Action.JOIN, tag -> {
            tag.putUUID("Player", friend.getUUID());
            tag.putInt("Team", blue.id());
        });
        arena.check(rivals.all().get(1).squad() == blue.id() && squads.ofPlayer(friend.getUUID()) == blue, "Nobody has joined the second team");
        press(player, CommandPacket.Action.RENAME, tag -> {
            tag.putInt("Team", red.id());
            tag.putString("Name", "Wolves");
        });
        press(player, CommandPacket.Action.PAINT, tag -> {
            tag.putInt("Team", red.id());
            tag.putString("Color", blue.color().getName());
        });
        arena.check(red.ownName().equals("Wolves") && red.color() != blue.color() && red.color() == Squad.COLORS.get(1), "Wrong name or color: " + red.color() + ", " + blue.color());
        press(player, CommandPacket.Action.BASE, tag -> tag.putInt("Team", red.id()));
        arena.check(red.base() != null && red.base().pos().equals(player.blockPosition()), "The base is somewhere else");
        press(player, CommandPacket.Action.EQUIP, tag -> {
            tag.putString("Group", Group.of(red).write());
            tag.putString("Loadout", Loadout.DIAMOND.name());
        });
        NemesisPlayer first = rivals.bodies().get(0);
        arena.check(first.getItemBySlot(EquipmentSlot.CHEST).is(Items.DIAMOND_CHESTPLATE) && !rivals.bodies().get(1).getItemBySlot(EquipmentSlot.CHEST).is(Items.DIAMOND_CHESTPLATE), "Wrong gear");
        player.getInventory().setItem(20, new ItemStack(Items.TRIDENT));
        press(player, CommandPacket.Action.EQUIP, tag -> {
            tag.putString("Group", Group.of(red).write());
            tag.putString("Loadout", Loadout.LIKE_ME.name());
        });
        arena.check(first.getInventory().countItem(Items.TRIDENT) == 1 && !first.getItemBySlot(EquipmentSlot.CHEST).is(Items.DIAMOND_CHESTPLATE), "He has not the same as the player");
        for (Duty duty : Duty.values()) {
            press(player, CommandPacket.Action.ORDER, tag -> {
                tag.putString("Group", Group.of(blue).write());
                tag.putString("Duty", duty.name());
                if (duty == Duty.ATTACK) {
                    tag.putUUID("Target", first.getUUID());
                }
            });
            arena.check(blue.order().duty() == duty, "The order " + duty + " did not arrive: " + blue.order());
        }
        press(player, CommandPacket.Action.ORDER, tag -> {
            tag.putString("Group", Group.of(rivals.all().get(0)).write());
            tag.putString("Duty", Duty.SURVIVE.name());
        });
        arena.check(squads.orderOf(rivals.all().get(0)).duty() == Duty.SURVIVE && red.order().duty() == Duty.HUNT, "The order for one of them went to all");
        press(player, CommandPacket.Action.FOLLOW, tag -> tag.putUUID("Nemesis", rivals.all().get(0).id()));
        arena.check(squads.orderOf(rivals.all().get(0)).duty() == Duty.HUNT, "He does not do what his team does");
        press(player, CommandPacket.Action.WAKE, tag -> tag.putString("Group", Group.ALL.write()));
        arena.check(squads.paused(), "They are not off");
        press(player, CommandPacket.Action.WAKE, tag -> {
            tag.putString("Group", Group.ALL.write());
            tag.putBoolean("On", true);
        });
        arena.check(!squads.paused(), "They are not on");

        BlockPos pos = helper.absolutePos(new BlockPos(18, Arena.FLOOR, 18));
        arena.level.setBlockAndUpdate(pos, Blocks.GOLD_BLOCK.defaultBlockState());
        Treasure treasure = squads.treasures().mark(arena.level, pos, player, null);
        press(player, CommandPacket.Action.GIVE_TREASURE, tag -> {
            tag.putUUID("Treasure", treasure.id());
            tag.putInt("Team", red.id());
        });
        arena.check(treasure.squad() == red.id(), "The treasure belongs to nobody");
        CompoundTag overview = Overview.write(player);
        arena.check(!overview.isEmpty(), "There is nothing to show");
        press(player, CommandPacket.Action.START, tag -> tag.put("Rules", new Match.Rules(Match.Mode.TEAMS, 5, 3, true, Group.ALL, "", false).save()));
        arena.check(squads.match() != null, "The game does not start");
        press(player, CommandPacket.Action.REFRESH, tag -> { });
        press(player, CommandPacket.Action.STOP, tag -> { });
        arena.check(squads.match() == null, "The game does not stop");
        press(player, CommandPacket.Action.UNMARK, tag -> tag.putUUID("Treasure", treasure.id()));
        arena.check(squads.treasures().all().isEmpty(), "It is still a treasure");
        press(player, CommandPacket.Action.EDIT, tag -> tag.putUUID("Nemesis", rivals.all().get(0).id()));
        press(player, CommandPacket.Action.CHOOSE, tag -> tag.putString("Group", Group.of(red).write()));
        arena.check(CommanderItem.groupOf(player).equals(Group.of(red)), "The tool is not for the red team");
        press(player, CommandPacket.Action.SEND_AWAY, tag -> tag.putUUID("Nemesis", rivals.all().get(0).id()));
        arena.check(rivals.bodies().size() == 1, "He is still here");
        press(player, CommandPacket.Action.CALL, tag -> tag.putUUID("Nemesis", rivals.all().get(0).id()));
        arena.check(rivals.bodies().size() == 2 && rivals.body(rivals.all().get(0)).distanceTo(player) < 6.0F, "He did not come when he was called");
        press(player, CommandPacket.Action.SPLIT, tag -> tag.putInt("Count", 2));
        press(player, CommandPacket.Action.REMOVE_TEAM, tag -> tag.putInt("Team", red.id()));
        press(player, CommandPacket.Action.REMOVE_TEAM, tag -> tag.putInt("Team", blue.id()));
        arena.check(squads.all().isEmpty() && rivals.all().stream().allMatch(rival -> rival.squad() == 0) && squads.ofPlayer(friend.getUUID()) == null, "Teams are still there");

        // Whatever a broken or malicious client sends must not harm the server
        for (CommandPacket.Action action : CommandPacket.Action.values()) {
            press(player, action, tag -> { });
            press(player, action, tag -> {
                tag.putString("Group", "team:99999");
                tag.putInt("Team", -7);
                tag.putInt("Count", 1_000_000);
                tag.putUUID("Nemesis", player.getUUID());
                tag.putUUID("Player", rivals.all().get(0).id());
                tag.putUUID("Treasure", player.getUUID());
                tag.putUUID("Target", player.getUUID());
                tag.putString("Duty", "PROTECT");
                tag.putString("Loadout", "nonsense");
                tag.putString("Color", "nonsense");
            });
        }
        helper.succeed();
    }

    @GameTest(template = Arena.TEMPLATE, batch = "commands", timeoutTicks = 200)
    public static void everyCommandWorks(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = arena.player(12, 6, GameType.CREATIVE);
        String name = player.getGameProfile().getName();
        Squads squads = SquadTests.squads(arena);
        arena.command("nemesis summon");
        arena.command("nemesis summon");
        arena.check(squads.rivals().bodies().size() == 2, "They did not come");
        arena.command("nemesis team split 2");
        arena.command("nemesis team list");
        arena.command("nemesis order all battle");
        arena.check(squads.standing().duty() == Duty.BATTLE, "They do not fight");
        arena.command("nemesis order red guard " + name);
        arena.command("nemesis order blue hunt");
        arena.command("nemesis order \"Nemesis 2\" survive");
        arena.command("nemesis order Nemesis hunt " + name);
        arena.check(squads.all().get(0).order().duty() == Duty.GUARD && squads.all().get(1).order().duty() == Duty.HUNT, "Wrong orders");
        arena.check(squads.orderOf(squads.rivals().byName("Nemesis 2")).duty() == Duty.SURVIVE && squads.orderOf(squads.rivals().byName("Nemesis")).isAbout(player.getUUID()), "Wrong orders for single ones");
        arena.command("nemesis team base red");
        arena.command("nemesis team join blue " + name);
        arena.command("nemesis team join red Nemesis_2");
        arena.check(squads.ofPlayer(player.getUUID()) == squads.all().get(1) && squads.rivals().byName("Nemesis 2").squad() == squads.all().get(0).id(), "Nobody has joined");
        arena.command("nemesis team leave " + name);
        arena.command("nemesis off");
        arena.command("nemesis on red");
        arena.command("nemesis off \"Nemesis 2\"");
        arena.command("nemesis on");
        arena.check(squads.rivals().all().stream().allMatch(squads::awake), "Somebody is still off");
        arena.command("nemesis game start everyone 3");
        arena.command("nemesis game stop");
        arena.command("nemesis game start survival");
        arena.command("nemesis game stop");
        arena.command("nemesis team remove red");
        arena.command("nemesis team new");
        arena.check(arena.server().getCommands().performPrefixedCommand(player.createCommandSourceStack().withPermission(2), "nemesis menu") == 1, "The screen does not open");
        for (String word : new String[]{"status", "brain", "memory", "profile", "tactics", "evolution", "reload"}) {
            arena.command("nemesis " + word);
        }
        helper.succeed();
    }
}

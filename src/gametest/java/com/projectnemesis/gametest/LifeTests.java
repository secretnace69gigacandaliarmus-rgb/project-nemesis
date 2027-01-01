package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.brain.memory.Habit;
import com.projectnemesis.brain.memory.PlayerProfile;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.rival.StarterGear;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Dying, coming back, leaving and following into other dimensions. */
@GameTestHolder(ProjectNemesis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LifeTests {
    private LifeTests() {
    }

    @GameTest(template = Arena.TEMPLATE, batch = "dies_and_returns", timeoutTicks = 800)
    public static void diesDropsHisLootAndComesBack(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.MIN_RETURN.set(5);
        NemesisConfig.MAX_RETURN.set(10);
        NemesisConfig.RETURN_DISTANCE.set(16);
        ServerPlayer player = arena.player(4, 4, GameType.CREATIVE);
        NemesisPlayer first = arena.nemesis(16, 16, new ItemStack(Items.IRON_SWORD));
        Rival rival = first.rival();
        first.getInventory().add(new ItemStack(Items.DIAMOND, 3));
        Vec3[] grave = {null};
        rival.learning(arena.server()).knowledge().experience = 77.0;
        helper.runAfterDelay(70, () -> {
            grave[0] = first.position();
            first.hurt(arena.level.damageSources().generic(), 10000.0F);
            arena.check(first.isDeadOrDying(), "He survived 10000 damage");
            arena.check(arena.itemsAround(grave[0]).stream().anyMatch(item -> item.getItem().is(Items.DIAMOND)), "What he had collected did not drop");
            arena.check(arena.itemsAround(grave[0]).stream().noneMatch(item -> item.getItem().is(Items.IRON_SWORD)), "His starter gear dropped");
        });
        helper.runAfterDelay(125, () -> arena.check(Rivals.get(arena.server()).body(rival) == null && rival.state() == Rival.State.AWAY, "He did not leave the game"));
        helper.startSequence().thenIdle(130).thenWaitUntil(() -> {
            NemesisPlayer second = Rivals.get(arena.server()).body(rival);
            arena.check(second != null && second != first, "He is not back yet");
            arena.check(second.isAlive() && second.getHealth() == 20.0F, "He came back with " + second.getHealth() + " health");
            arena.check(second.getInventory().countItem(Items.IRON_SWORD) == 1 && second.getInventory().countItem(Items.DIAMOND) == 0, "He came back with the wrong things");
            arena.check(second.nemesisBrain().learning().knowledge().experience == 77.0, "He has forgotten everything");
            arena.check(second.distanceTo(player) < 60.0F, "He is too far away");
        }).thenSucceed();
    }

    /** A better sword lies on the path, and the best one behind walls nobody can break. */
    @GameTest(template = Arena.TEMPLATE, batch = "out_of_reach", timeoutTicks = 1600)
    public static void doesNotWasteTimeOnThingsHeCannotReach(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.fill(Blocks.DIRT_PATH, 1, Arena.FLOOR - 1, 1, 22, Arena.FLOOR - 1, 22);
        arena.fill(Blocks.BEDROCK, 6, Arena.FLOOR, 2, 8, Arena.FLOOR + 2, 4);
        arena.fill(Blocks.AIR, 7, Arena.FLOOR, 3, 7, Arena.FLOOR + 1, 3);
        NemesisPlayer nemesis = arena.nemesis(3.5, 3.5, new ItemStack(Items.STONE_SWORD));
        ItemEntity caged = arena.drop(7.5, 3.5, new ItemStack(Items.NETHERITE_SWORD));
        arena.drop(3.5, 7.5, new ItemStack(Items.IRON_SWORD));
        // So far away that he has time for other things
        ServerPlayer player = arena.player(21.5, 21.5, GameType.SURVIVAL);
        Arena.toughen(player);
        int[] armed = {0};
        helper.onEachTick(() -> armed[0] = armed[0] == 0 && nemesis.getInventory().countItem(Items.IRON_SWORD) > 0 ? (int) helper.getTick() : armed[0]);
        helper.succeedWhen(() -> {
            arena.check(caged.isAlive(), "He got it out of there");
            arena.check(armed[0] > 0, "He has not picked up the better sword, " + SquadTests.state(nemesis));
            arena.check(player.getHealth() < 1000.0F, "He does not hunt anymore, " + SquadTests.state(nemesis));
            ProjectNemesis.LOGGER.info("[Measured] Picked up after {} ticks, first hit after {}", armed[0], helper.getTick());
        });
    }

    /** In a long game he dies a hundred times, so nothing may hold on to the bodies he has left behind. */
    @GameTest(template = Arena.TEMPLATE, batch = "old_bodies", timeoutTicks = 6000)
    public static void oldBodiesDoNotStayInMemory(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.MIN_RETURN.set(1);
        NemesisConfig.MAX_RETURN.set(1);
        NemesisConfig.RETURN_DISTANCE.set(16);
        Arena.toughen(arena.player(12, 12, GameType.SURVIVAL));
        Rival rival = arena.nemesis(8, 12, Duels.IRON).rival();
        Rivals rivals = Rivals.get(arena.server());
        List<WeakReference<NemesisPlayer>> bodies = new ArrayList<>();
        int[] clock = {0};
        helper.onEachTick(() -> {
            NemesisPlayer body = rivals.body(rival);
            clock[0]++;
            if (body != null && body.isAlive()) {
                if (bodies.isEmpty() || bodies.get(bodies.size() - 1).get() != body) {
                    bodies.add(new WeakReference<>(body));
                    clock[0] = 0;
                }
                if (clock[0] == 60) {
                    // Long enough to hunt and to fight
                    body.hurt(arena.level.damageSources().genericKill(), 10_000.0F);
                    if (bodies.size() == 8) {
                        rivals.dismiss(rival);
                    }
                }
                return;
            }
            if (bodies.size() == 8 && clock[0] == 440) {
                // Everybody remembers who has hit him, and this player is none who ever forgets it
                List.copyOf(arena.server().getPlayerList().getPlayers()).forEach(arena.server().getPlayerList()::remove);
            }
            if (bodies.size() == 8 && clock[0] == 460) {
                System.gc();
                long left = bodies.stream().filter(old -> old.get() != null).count();
                ProjectNemesis.LOGGER.info("[Measured] {} of {} bodies are still in memory", left, bodies.size());
                arena.check(left == 0, left + " of " + bodies.size() + " bodies are still in memory");
                helper.succeed();
            }
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "erase", timeoutTicks = 400)
    public static void erasingLeavesNothingBehind(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.player(4, 4, GameType.CREATIVE);
        Rival rival = arena.nemesis(16, 16).rival();
        Path world = arena.server().getWorldPath(LevelResource.ROOT);
        Path memory = world.resolve("projectnemesis").resolve(rival.id().toString());
        Path player = arena.server().getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(rival.id() + ".dat");
        rival.learning(arena.server()).memory().save(true);
        Rivals.get(arena.server()).dismiss(rival);
        arena.check(Files.isDirectory(memory) && Files.isRegularFile(player), "Nothing was saved");
        Rivals.get(arena.server()).forget(rival);
        helper.succeedWhen(() -> {
            Arena.waitInRealTime();
            arena.check(!Files.exists(memory) && !Files.exists(player), "His files are still there");
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "mirror_gear")
    public static void bringsTheSameGearAsHisPrey(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = arena.player(4, 4, GameType.SURVIVAL);
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.enchant(net.minecraft.world.item.enchantment.Enchantments.SHARPNESS, 3);
        sword.setHoverName(net.minecraft.network.chat.Component.literal("Mine"));
        player.getInventory().setItem(20, sword);
        player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        NemesisPlayer nemesis = Rivals.get(arena.server()).summon(arena.level, arena.at(18, 18), player);
        ItemStack his = nemesis.getInventory().items.stream().filter(stack -> stack.is(Items.DIAMOND_SWORD)).findFirst().orElse(ItemStack.EMPTY);
        arena.check(!his.isEmpty() && his.getEnchantmentLevel(net.minecraft.world.item.enchantment.Enchantments.SHARPNESS) == 3, "He has no equal sword");
        arena.check(!his.hasCustomHoverName() && StarterGear.isMarked(his), "The copy is not clean");
        arena.check(nemesis.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE) && nemesis.getItemBySlot(EquipmentSlot.HEAD).isEmpty(), "He wears something else");
        helper.succeed();
    }

    @GameTest(template = Arena.TEMPLATE, batch = "axe_against_shield")
    public static void bringsAnAxeForSomebodyWhoHidesBehindHisShield(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = arena.player(4, 4, GameType.SURVIVAL);
        Arena.fill(player, new ItemStack(Items.IRON_SWORD), new ItemStack(Items.SHIELD));
        Rivals rivals = Rivals.get(arena.server());
        NemesisPlayer first = rivals.summon(arena.level, arena.at(18, 18), player);
        arena.check(first.getInventory().countItem(Items.IRON_SWORD) == 1 && first.getInventory().countItem(Items.SHIELD) == 1, "He has not the same as his prey");
        arena.check(first.getInventory().countItem(Items.IRON_AXE) == 0, "He knows about the shield before he has seen it");
        PlayerProfile profile = first.nemesisBrain().learning().knowledge().player(player.getUUID(), "Turtle");
        profile.fights = 1;
        for (int i = 0; i < 100; i++) {
            profile.observe(Habit.SHIELD, i % 2 == 0);
        }
        rivals.dismiss(first.rival());
        NemesisPlayer second = rivals.summon(arena.level, arena.at(18, 18), player);
        arena.check(second.rival() == first.rival(), "Somebody else came");
        arena.check(second.getInventory().countItem(Items.IRON_AXE) == 1, "He did not bring an axe");
        helper.succeed();
    }

    @GameTest(template = Arena.TEMPLATE, batch = "leaves_when_alone", timeoutTicks = 200)
    public static void leavesWithTheLastPlayerAndContinuesLater(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = arena.player(4, 4, GameType.CREATIVE);
        NemesisPlayer nemesis = arena.nemesis(15, 15, new ItemStack(Items.IRON_AXE), new ItemStack(Items.IRON_BOOTS));
        Rival rival = nemesis.rival();
        nemesis.setHealth(13.0F);
        nemesis.getInventory().add(new ItemStack(Items.EMERALD, 7));
        helper.startSequence().thenIdle(3).thenExecute(() -> arena.server().getPlayerList().remove(player)).thenIdle(3).thenExecute(() -> {
            arena.check(Rivals.get(arena.server()).body(rival) == null, "He plays on although nobody is there");
            arena.player(4, 4, GameType.CREATIVE);
        }).thenIdle(3).thenExecute(() -> {
            NemesisPlayer again = Rivals.get(arena.server()).body(rival);
            arena.check(again != null, "He did not come back");
            arena.check(again.getHealth() >= 13.0F && again.getHealth() < 16.0F, "Health " + again.getHealth());
            arena.check(again.getInventory().countItem(Items.EMERALD) == 7 && again.getItemBySlot(EquipmentSlot.FEET).is(Items.IRON_BOOTS), "He lost his things");
            arena.check(again.position().distanceTo(nemesis.position()) < 3.0, "He is somewhere else");
        }).thenSucceed();
    }

    @GameTest(template = Arena.TEMPLATE, batch = "night", timeoutTicks = 400)
    public static void playersCanSleepAlthoughHeDoesNot(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.HUNTING.set(false);
        arena.level.setDayTime(14000);
        BlockPos foot = new BlockPos(4, Arena.FLOOR, 4);
        helper.setBlock(foot, Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.EAST).setValue(BedBlock.PART, BedPart.FOOT));
        helper.setBlock(foot.east(), Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.EAST).setValue(BedBlock.PART, BedPart.HEAD));
        Puppet puppet = arena.puppet(4.5, 6, new Style());
        arena.nemesis(20, 20);
        helper.runAfterDelay(20, () -> puppet.startSleepInBed(helper.absolutePos(foot.east()))
                .ifLeft(problem -> helper.fail("Cannot sleep: " + problem)));
        helper.getLevel().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(true, arena.server());
        helper.succeedWhen(() -> arena.check(arena.level.getDayTime() % 24000 < 2000 && !puppet.isSleeping(), "It is still night: " + arena.level.getDayTime()));
    }

    @GameTest(template = Arena.TEMPLATE, batch = "nether", timeoutTicks = 2400)
    public static void followsIntoTheNether(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerLevel nether = arena.server().getLevel(Level.NETHER);
        if (nether == null) {
            ProjectNemesis.LOGGER.warn("[Measured] This test world has no Nether");
            helper.succeed();
            return;
        }
        Puppet puppet = arena.puppet(12, 12, new Style());
        Arena.toughen(puppet);
        NemesisPlayer nemesis = arena.nemesis(6, 12, new ItemStack(Items.IRON_SWORD), new ItemStack(Items.COBBLESTONE, 64), new ItemStack(Items.IRON_PICKAXE));
        Arena.toughen(nemesis);
        helper.runAfterDelay(10, () -> {
            // The portal does the same to everybody who goes through it
            puppet.handleInsidePortal(puppet.blockPosition());
            puppet.setPortalCooldown();
            puppet.changeDimension(nether);
        });
        helper.succeedWhen(() -> {
            arena.check(puppet.level() == nether, "The player has not travelled");
            arena.check(nemesis.level() == nether, "He has not followed yet, " + nemesis.nemesisBrain().hunter().activity());
            arena.check(nemesis.isAlive() && !nemesis.isChangingDimension(), "He did not arrive well");
        });
    }
}

package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.entity.NemesisEntity;
import com.projectnemesis.registry.ModEntities;
import com.projectnemesis.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;

/** Registration, senses, movement and fighting on a real server. */
@GameTestHolder(ProjectNemesis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BodyTests {
    private BodyTests() {
    }

    @GameTest(template = Arena.TEMPLATE, batch = "registration")
    public static void isRegisteredWithValidAttributes(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        EntityType<NemesisEntity> type = ModEntities.NEMESIS.get();
        arena.check(ProjectNemesis.id("nemesis").equals(ForgeRegistries.ENTITY_TYPES.getKey(type)), "Wrong registry name");
        arena.check(type.getCategory() == MobCategory.MONSTER, "Wrong category");
        NemesisEntity nemesis = arena.nemesis(12, 12);
        arena.check(nemesis.getHealth() == 40.0F && nemesis.getMaxHealth() == 40.0F, "Wrong health: " + nemesis.getHealth());
        arena.check(nemesis.getAttributeValue(Attributes.ATTACK_DAMAGE) == 4.0, "Wrong attack damage");
        arena.check(nemesis.getAttributeValue(Attributes.ATTACK_SPEED) == 4.0, "Wrong attack speed");
        arena.check(nemesis.getAttribute(Attributes.ATTACK_KNOCKBACK) != null, "Attack knockback is missing, every hit would crash");
        LootTable loot = arena.level.getServer().getLootData().getLootTable(type.getDefaultLootTable());
        arena.check(loot != LootTable.EMPTY, "The loot table was not loaded");
        helper.succeed();
    }

    @GameTest(template = Arena.TEMPLATE, batch = "spawn_egg")
    public static void spawnEggWorks(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = arena.player(6, 6, GameType.CREATIVE);
        ItemStack egg = new ItemStack(ModItems.NEMESIS_SPAWN_EGG.get());
        player.setItemInHand(InteractionHand.MAIN_HAND, egg);
        BlockPos ground = helper.absolutePos(new BlockPos(8, Arena.FLOOR - 1, 6));
        egg.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(ground), Direction.UP, ground, false)));
        helper.succeedWhen(() -> helper.assertEntityPresent(ModEntities.NEMESIS.get(), new BlockPos(8, Arena.FLOOR, 6), 2.0));
    }

    @GameTest(template = Arena.TEMPLATE, batch = "hunts_player", timeoutTicks = 300)
    public static void huntsAVisiblePlayer(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisEntity nemesis = arena.nemesis(4, 12);
        ServerPlayer player = arena.player(18, 12, GameType.SURVIVAL);
        helper.succeedWhen(() -> {
            arena.check(nemesis.getTarget() == player, "He does not go for the visible player");
            arena.check(nemesis.isAggressive(), "He does not raise his guard");
            arena.check(player.getHealth() < player.getMaxHealth(), "He has not hit the player yet, distance " + nemesis.distanceTo(player));
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "ignores_creative", timeoutTicks = 200)
    public static void leavesCreativePlayersAlone(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisEntity nemesis = arena.nemesis(8, 12);
        arena.player(12, 12, GameType.CREATIVE);
        helper.onEachTick(() -> arena.check(nemesis.getTarget() == null, "He attacks a player in creative mode"));
        helper.runAfterDelay(100, helper::succeed);
    }

    @GameTest(template = Arena.TEMPLATE, batch = "no_x_ray", timeoutTicks = 200)
    public static void doesNotSeeThroughWalls(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.wall(11, 1, 11, 22);
        NemesisEntity nemesis = arena.nemesis(8, 12);
        arena.player(15, 12, GameType.SURVIVAL);
        helper.onEachTick(() -> arena.check(nemesis.getTarget() == null, "He noticed a player behind a wall"));
        helper.runAfterDelay(120, helper::succeed);
    }

    /** The player is seen at one spot, then hides in a closed cell far away. Nemesis may only search the first spot. */
    @GameTest(template = Arena.TEMPLATE, batch = "last_seen", timeoutTicks = 400)
    public static void searchesWhereHeLastSawThePlayer(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.wall(18, 18, 22, 18);
        arena.wall(18, 18, 18, 22);
        NemesisEntity nemesis = arena.nemesis(3, 14);
        ServerPlayer player = arena.player(14, 3.5, GameType.SURVIVAL);
        Vec3 seen = arena.at(14, 3.5);
        Vec3 hideout = arena.at(20.5, 20.5);
        helper.startSequence()
                .thenWaitUntil(() -> arena.check(nemesis.isAggressive() && nemesis.distanceTo(player) < 13.0F, "He has not started the chase"))
                .thenExecute(() -> arena.move(player, 20.5, 20.5))
                .thenWaitUntil(() -> {
                    arena.check(nemesis.position().distanceTo(hideout) > 9.0, "He follows a player he cannot see");
                    arena.check(nemesis.position().distanceTo(seen) < 2.0, "He has not reached the last known position, distance "
                            + nemesis.position().distanceTo(seen));
                })
                .thenExecuteFor(40, () -> arena.check(nemesis.position().distanceTo(hideout) > 9.0, "He knows where the player hides"))
                .thenExecute(() -> arena.check(!nemesis.isAggressive(), "He keeps his guard up although nobody is there"))
                .thenSucceed();
    }

    @GameTest(template = Arena.TEMPLATE, batch = "fights_back", timeoutTicks = 600)
    public static void fightsBackAndWins(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisEntity nemesis = arena.nemesis(8, 12);
        Husk husk = arena.spawn(EntityType.HUSK, 14, 12);
        husk.setTarget(nemesis);
        nemesis.hurt(arena.level.damageSources().mobAttack(husk), 1.0F);
        helper.succeedWhen(() -> {
            arena.check(!husk.isAlive(), "The husk is still alive with " + husk.getHealth() + " health");
            arena.check(nemesis.isAlive() && nemesis.getHealth() > 20.0F, "One husk hurt him too much: " + nemesis.getHealth());
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "allies", timeoutTicks = 200)
    public static void doesNotFightHisOwnKind(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisEntity first = arena.nemesis(10, 12);
        NemesisEntity second = arena.nemesis(13, 12);
        first.hurt(arena.level.damageSources().mobAttack(second), 1.0F);
        helper.onEachTick(() -> arena.check(first.getTarget() == null && second.getTarget() == null, "Two Nemesis fight each other"));
        helper.runAfterDelay(80, helper::succeed);
    }

    @GameTest(template = Arena.TEMPLATE, batch = "pace_fists", timeoutTicks = 300)
    public static void fistsHavePace(GameTestHelper helper) {
        checkPace(helper, null, 16);
    }

    @GameTest(template = Arena.TEMPLATE, batch = "pace_sword", timeoutTicks = 300)
    public static void swordHasPace(GameTestHelper helper) {
        checkPace(helper, Items.IRON_SWORD, 20);
    }

    @GameTest(template = Arena.TEMPLATE, batch = "pace_axe", timeoutTicks = 300)
    public static void axeHasPace(GameTestHelper helper) {
        checkPace(helper, Items.IRON_AXE, 36);
    }

    /** Lets him hit a target that does not move and measures the time between the hits. */
    private static void checkPace(GameTestHelper helper, Item weapon, int expectedTicks) {
        Arena arena = Arena.enter(helper);
        NemesisEntity nemesis = arena.nemesis(10, 12);
        if (weapon != null) {
            nemesis.setGear(EquipmentSlot.MAINHAND, new ItemStack(weapon));
        }
        Husk dummy = arena.dummy(EntityType.HUSK, 11.5, 12);
        nemesis.setTarget(dummy);
        List<Long> hits = new ArrayList<>();
        float[] health = {dummy.getHealth()};
        helper.onEachTick(() -> {
            if (dummy.getHealth() < health[0]) {
                health[0] = dummy.getHealth();
                hits.add(arena.level.getGameTime());
            }
        });
        helper.succeedWhen(() -> {
            arena.check(hits.size() >= 5, "Only " + hits.size() + " hits so far");
            for (int i = 1; i < hits.size(); i++) {
                long pause = hits.get(i) - hits.get(i - 1);
                arena.check(pause == expectedTicks, "Pause of " + pause + " ticks instead of " + expectedTicks);
            }
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "reach")
    public static void hitsOnlyWithinReachAndNotThroughWalls(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisEntity nemesis = arena.nemesis(5.5, 5.5);
        nemesis.setNoAi(true);
        Husk far = arena.dummy(EntityType.HUSK, 9.0, 5.5);
        Husk behindWall = arena.dummy(EntityType.HUSK, 7.5, 5.5);
        arena.wall(6, 5, 6, 5);
        Husk near = arena.dummy(EntityType.HUSK, 5.5, 7.5);
        helper.runAfterDelay(5, () -> {
            arena.check(!nemesis.isWithinMeleeAttackRange(far) && !nemesis.tryMeleeAttack(far), "He reaches too far");
            arena.check(nemesis.isWithinMeleeAttackRange(behindWall), "The target behind the wall should be close enough");
            arena.check(!nemesis.tryMeleeAttack(behindWall), "He hits through a wall");
            arena.check(nemesis.isAttackReady(), "A refused attack must not cost time");
            arena.check(nemesis.tryMeleeAttack(near), "He does not hit a target right in front of him");
            arena.check(!nemesis.isAttackReady() && !nemesis.tryMeleeAttack(near), "He can strike again without a pause");
            helper.succeed();
        });
    }

    /** Faster than a walking player (4.3 blocks per second), slower than a sprinting one (5.6). */
    @GameTest(template = Arena.TEMPLATE, batch = "speed", timeoutTicks = 300)
    public static void playersCanOutrunHimBySprinting(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisEntity nemesis = arena.nemesis(2, 12);
        nemesis.setTarget(arena.dummy(EntityType.HUSK, 21, 12));
        double startLine = arena.at(6, 12).x;
        double finishLine = arena.at(17, 12).x;
        double[] start = new double[2];
        helper.onEachTick(() -> {
            if (start[1] == 0.0 && nemesis.getX() >= startLine) {
                start[0] = nemesis.getX();
                start[1] = arena.level.getGameTime();
            }
        });
        helper.succeedWhen(() -> {
            arena.check(nemesis.getX() >= finishLine, "He has not crossed the finish line");
            double speed = (nemesis.getX() - start[0]) / (arena.level.getGameTime() - start[1]) * 20.0;
            ProjectNemesis.LOGGER.info("Pursuit speed: {} blocks per second", String.format("%.2f", speed));
            arena.check(speed > 4.4 && speed < 5.5, "Speed is " + speed + " blocks per second");
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "doors", timeoutTicks = 400)
    public static void opensAndClosesDoors(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.wall(11, 1, 11, 22);
        BlockPos door = new BlockPos(11, Arena.FLOOR, 12);
        BlockState oak = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.EAST);
        helper.setBlock(door.above(), Blocks.AIR);
        helper.setBlock(door, oak.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        helper.setBlock(door.above(), oak.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        NemesisEntity nemesis = arena.nemesis(8.5, 12.5);
        Vec3 goal = arena.at(15.5, 12.5);
        helper.onEachTick(() -> {
            if (nemesis.getNavigation().isDone() && nemesis.getX() < goal.x - 2.0) {
                nemesis.getNavigation().moveTo(goal.x, goal.y, goal.z, 1.0);
            }
        });
        helper.succeedWhen(() -> {
            arena.check(nemesis.getX() > arena.at(13, 12).x, "He does not get through the door");
            arena.check(!helper.getBlockState(door).getValue(DoorBlock.OPEN), "He leaves the door open");
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "pick_up", timeoutTicks = 200)
    public static void picksUpWeaponsAndArmorButNoJunk(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisEntity nemesis = arena.nemesis(12.5, 12.5);
        Vec3 position = arena.at(12.5, 12.5);
        helper.spawnItem(Items.DIRT, 12.5F, Arena.FLOOR, 12.0F);
        helper.spawnItem(Items.IRON_SWORD, 12.5F, Arena.FLOOR, 13.0F);
        helper.spawnItem(Items.IRON_CHESTPLATE, 12.0F, Arena.FLOOR, 12.5F);
        helper.succeedWhen(() -> {
            arena.check(nemesis.getMainHandItem().is(Items.IRON_SWORD), "He did not take the sword but holds " + nemesis.getMainHandItem());
            arena.check(nemesis.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE), "He did not put on the chestplate");
            arena.check(nemesis.tickCount > 20, "Give him some time");
            arena.check(arena.itemsAround(nemesis).stream().anyMatch(item -> item.getItem().is(Items.DIRT)), "He took the dirt near " + position);
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "peaceful", timeoutTicks = 200)
    public static void staysOnPeacefulAndLeavesPlayersAlone(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisEntity nemesis = arena.nemesis(8, 12);
        arena.player(14, 12, GameType.SURVIVAL);
        arena.level.getServer().setDifficulty(Difficulty.PEACEFUL, true);
        helper.onEachTick(() -> arena.check(nemesis.isAlive() && nemesis.getTarget() == null, "He vanished or attacks on peaceful"));
        helper.runAfterDelay(60, () -> {
            arena.level.getServer().setDifficulty(Difficulty.NORMAL, true);
            helper.succeed();
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "no_despawn", timeoutTicks = 200)
    public static void doesNotDespawnWhenPlayersAreFarAway(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisEntity nemesis = ModEntities.NEMESIS.get().create(arena.level);
        Husk ordinaryMonster = EntityType.HUSK.create(arena.level);
        Vec3 position = arena.at(12, 12);
        nemesis.moveTo(position.x, position.y, position.z, 0.0F, 0.0F);
        ordinaryMonster.moveTo(position.x + 2.0, position.y, position.z, 0.0F, 0.0F);
        arena.level.addFreshEntity(nemesis);
        arena.level.addFreshEntity(ordinaryMonster);
        ServerPlayer player = arena.player(12, 12, GameType.CREATIVE);
        player.absMoveTo(position.x + 5000.0, position.y, position.z);
        nemesis.checkDespawn();
        ordinaryMonster.checkDespawn();
        arena.check(ordinaryMonster.isRemoved(), "The test does not test anything, even an ordinary monster stays");
        arena.check(!nemesis.isRemoved(), "He despawned");
        helper.succeed();
    }
}

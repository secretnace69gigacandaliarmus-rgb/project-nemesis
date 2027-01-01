package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.fight.Rules;
import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.registry.ModItems;
import com.projectnemesis.rival.Rivals;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Consumer;

/** He is a player: joining, moving, reach, hunting, digging and building on a real server. */
@GameTestHolder(ProjectNemesis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BodyTests {
    private static final ItemStack SWORD = new ItemStack(Items.IRON_SWORD);

    private BodyTests() {
    }

    @GameTest(template = Arena.TEMPLATE, batch = "is_a_player")
    public static void isAPlayerLikeAnyOther(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer other = arena.player(4, 4, GameType.CREATIVE);
        NemesisPlayer nemesis = arena.nemesis(12, 12);
        arena.check(arena.server().getPlayerList().getPlayers().contains(nemesis), "He is not on the player list");
        arena.check(nemesis.getType() == EntityType.PLAYER, "He is no player");
        arena.check(nemesis.getBbWidth() == other.getBbWidth() && nemesis.getBbHeight() == other.getBbHeight(), "He has another size");
        arena.check(nemesis.getMaxHealth() == other.getMaxHealth() && nemesis.getHealth() == 20.0F, "He has other health: " + nemesis.getHealth());
        arena.check(nemesis.getEntityReach() == 3.0, "He reaches " + nemesis.getEntityReach() + " blocks");
        arena.check(nemesis.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, "He is not in survival mode");
        arena.check(nemesis.position().distanceTo(arena.at(12, 12)) < 0.1, "He is somewhere else: " + nemesis.position());
        arena.check(nemesis.getGameProfile().getName().equals("Nemesis"), "Wrong name");
        helper.succeed();
    }

    @GameTest(template = Arena.TEMPLATE, batch = "challenge_item")
    public static void theChallengeCallsHim(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = arena.player(6, 6, GameType.SURVIVAL);
        ItemStack letter = new ItemStack(ModItems.NEMESIS_SPAWN_EGG.get(), 2);
        player.setItemInHand(InteractionHand.MAIN_HAND, letter);
        BlockPos ground = helper.absolutePos(new BlockPos(14, Arena.FLOOR - 1, 14));
        letter.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(ground), Direction.UP, ground, false)));
        arena.check(letter.getCount() == 1, "The letter was not used up");
        arena.check(Rivals.get(arena.server()).bodies().size() == 1, "He did not come");
        NemesisPlayer nemesis = Rivals.get(arena.server()).bodies().get(0);
        helper.succeedWhen(() -> arena.check(nemesis.nemesisBrain().prey() == player, "He does not hunt the one who called him"));
    }

    /** "pvp=false" in the settings of a server protects people from each other, not from him. */
    @GameTest(template = Arena.TEMPLATE, batch = "pvp_off", timeoutTicks = 400)
    public static void fightsWherePlayersMayNotFightEachOther(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.server().setPvpAllowed(false);
        ServerPlayer player = arena.player(12, 12, GameType.SURVIVAL);
        arena.nemesis(6, 12, SWORD);
        helper.succeedWhen(() -> {
            arena.check(player.getHealth() < player.getMaxHealth(), "He cannot hurt the player");
            arena.check(!arena.server().isPvpAllowed(), "The setting has changed");
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "hunts_and_hits", timeoutTicks = 400)
    public static void findsAndHitsAPlayerBehindAWall(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.wall(11, 1, 11, 19);
        NemesisPlayer nemesis = arena.nemesis(4, 4, SWORD);
        ServerPlayer player = arena.player(18, 4, GameType.SURVIVAL);
        helper.succeedWhen(() -> arena.check(player.getHealth() < player.getMaxHealth(), "He has not hit the player yet, distance " + nemesis.distanceTo(player)
                + ", " + nemesis.nemesisBrain().hunter().activity()));
    }

    /** Measures every hit twice: from where he is, and from where the other player sees him, which is three ticks behind. */
    @GameTest(template = Arena.TEMPLATE, batch = "fair_reach", timeoutTicks = 1700)
    public static void neverHitsFromTooFarAway(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        Style runner = new Style();
        runner.hitAndRun = 1.0F;
        runner.strafe = 1.0F;
        Puppet puppet = arena.puppet(16, 12, runner, SWORD);
        Arena.toughen(puppet);
        NemesisPlayer nemesis = arena.nemesis(6, 12, SWORD);
        Arena.toughen(nemesis);
        puppet.fight(nemesis);
        Deque<Vec3> eyes = new ArrayDeque<>();
        double[] farthest = {0.0, 0.0};
        int[] hits = {0};
        Consumer<AttackEntityEvent> listener = event -> {
            if (event.getEntity() == nemesis && event.getTarget() == puppet) {
                hits[0]++;
                farthest[0] = Math.max(farthest[0], Math.sqrt(puppet.getBoundingBox().distanceToSqr(nemesis.getEyePosition())));
                if (eyes.size() > Rules.SEEN_DELAY) {
                    farthest[1] = Math.max(farthest[1], Math.sqrt(puppet.getBoundingBox().distanceToSqr(eyes.peekFirst())));
                }
            }
        };
        MinecraftForge.EVENT_BUS.addListener(listener);
        helper.onEachTick(() -> {
            eyes.addLast(nemesis.getEyePosition());
            while (eyes.size() > Rules.SEEN_DELAY + 1) {
                eyes.removeFirst();
            }
        });
        helper.runAfterDelay(1600, () -> {
            MinecraftForge.EVENT_BUS.unregister(listener);
            ProjectNemesis.LOGGER.info("[Measured] {} hits, farthest {} blocks, as the other one sees it {} blocks", hits[0], farthest[0], farthest[1]);
            arena.check(hits[0] >= 5, "Only " + hits[0] + " hits, that proves nothing");
            arena.check(farthest[0] <= 3.0001, "A hit from " + farthest[0] + " blocks");
            arena.check(farthest[1] <= 3.35, "A hit that looked like " + farthest[1] + " blocks");
            helper.succeed();
        });
    }

    /** Far outside of the land that players keep loaded. He needs his own chunks to move at all. */
    @GameTest(template = Arena.TEMPLATE, batch = "comes_from_afar", timeoutTicks = 2400)
    public static void comesFromFarAwayAndLoadsHisOwnChunks(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = arena.player(12, 12, GameType.SURVIVAL);
        Vec3 start = arena.at(12, 12).add(300.0, 0.0, 40.0);
        BlockPos spot = arena.level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, loaded(arena, BlockPos.containing(start)));
        NemesisPlayer nemesis = arena.nemesis(Vec3.atBottomCenterOf(spot), SWORD, new ItemStack(Items.COOKED_BEEF, 32), new ItemStack(Items.STONE_PICKAXE));
        double[] log = {nemesis.distanceTo(player), 0.0};
        boolean[] runs = {false};
        int[] ticks = {0};
        Vec3[] last = {nemesis.position()};
        helper.onEachTick(() -> {
            ticks[0]++;
            double step = nemesis.position().subtract(last[0]).horizontalDistance();
            last[0] = nemesis.position();
            if (step < 5.0) {
                log[1] = Math.max(log[1], step);
            }
            runs[0] |= nemesis.distanceTo(player) > 150.0F && arena.level.isPositionEntityTicking(nemesis.blockPosition());
        });
        helper.succeedWhen(() -> {
            arena.check(player.getHealth() < player.getMaxHealth(), "He is still " + nemesis.distanceTo(player) + " blocks away after " + ticks[0] + " ticks, "
                    + nemesis.nemesisBrain().hunter().activity());
            ProjectNemesis.LOGGER.info("[Measured] {} blocks in {} ticks, {} blocks per second, fastest step {}", log[0], ticks[0], log[0] / ticks[0] * 20.0, log[1]);
            arena.check(runs[0], "The land around him never ran while he was far away");
            arena.check(log[1] < 0.75, "He moved " + log[1] + " blocks in one tick, no player can do that");
        });
    }

    /** With the sprint key a player swims about as fast as he runs. */
    @GameTest(template = Arena.TEMPLATE, batch = "swims", timeoutTicks = 900)
    public static void swimsFastAndComesUpToBreathe(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        BlockPos island = arena.level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING,
                loaded(arena, BlockPos.containing(arena.at(12, 12).add(0.0, 0.0, -300.0))));
        BlockPos.betweenClosed(island.offset(-45, -3, -45), island.offset(45, -1, 45)).forEach(pos -> arena.level.setBlock(pos, Blocks.WATER.defaultBlockState(), 2));
        arena.level.setBlock(island.below(), Blocks.STONE.defaultBlockState(), 2);
        ServerPlayer player = arena.player(12, 12, GameType.SURVIVAL);
        arena.move(player, Vec3.atBottomCenterOf(island));
        NemesisPlayer nemesis = arena.nemesis(Vec3.atBottomCenterOf(island.offset(-48, 0, 0)), SWORD);
        int[] ticks = {0};
        int[] air = {nemesis.getAirSupply()};
        double[] from = {0.0};
        helper.onEachTick(() -> {
            if (nemesis.isInWater()) {
                if (ticks[0]++ == 0) {
                    from[0] = nemesis.distanceTo(player);
                }
                air[0] = Math.min(air[0], nemesis.getAirSupply());
            }
        });
        helper.succeedWhen(() -> {
            arena.check(ticks[0] > 0 && nemesis.distanceTo(player) < 3.5F, "He is still " + nemesis.distanceTo(player) + " blocks away after swimming for " + ticks[0]
                    + " ticks, " + nemesis.nemesisBrain().hunter().activity());
            double speed = (from[0] - 3.5) / ticks[0] * 20.0;
            ProjectNemesis.LOGGER.info("[Measured] Swam {} blocks in {} ticks, {} blocks per second, least air {}", from[0] - 3.5, ticks[0], speed, air[0]);
            arena.check(speed > 3.0 && speed < 6.5, "He swims " + speed + " blocks per second");
            arena.check(air[0] > 60, "He nearly drowned");
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "sea_tower", timeoutTicks = 900)
    public static void climbsATowerThatStandsInTheSea(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        BlockPos base = arena.level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING,
                loaded(arena, BlockPos.containing(arena.at(12, 12).add(0.0, 0.0, 300.0))));
        BlockPos.betweenClosed(base.offset(-20, -3, -20), base.offset(20, -1, 20)).forEach(pos -> arena.level.setBlock(pos, Blocks.WATER.defaultBlockState(), 2));
        BlockPos.betweenClosed(base, base.above(5)).forEach(pos -> arena.level.setBlock(pos, Blocks.OBSIDIAN.defaultBlockState(), 2));
        ServerPlayer player = arena.player(12, 12, GameType.SURVIVAL);
        arena.move(player, Vec3.atBottomCenterOf(base.above(6)));
        NemesisPlayer nemesis = arena.nemesis(Vec3.atBottomCenterOf(base.offset(-22, 0, 0)), SWORD, new ItemStack(Items.COBBLESTONE, 64));
        helper.succeedWhen(() -> arena.check(player.getHealth() < player.getMaxHealth(), "He has not reached the player, "
                + nemesis.position().subtract(Vec3.atBottomCenterOf(base)) + " from the tower, " + nemesis.nemesisBrain().hunter().activity()));
    }

    /** The room is so small that he is close enough before he is inside. */
    @GameTest(template = Arena.TEMPLATE, batch = "tiny_room", timeoutTicks = 900)
    public static void digsThroughTheLastWall(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.fill(Blocks.COBBLESTONE, 16, Arena.FLOOR, 11, 18, Arena.FLOOR + 2, 13);
        arena.fill(Blocks.AIR, 17, Arena.FLOOR, 12, 17, Arena.FLOOR + 1, 12);
        NemesisPlayer nemesis = arena.nemesis(4, 12, SWORD, new ItemStack(Items.STONE_PICKAXE));
        ServerPlayer player = arena.player(17.5, 12.5, GameType.SURVIVAL);
        helper.succeedWhen(() -> arena.check(player.getHealth() < player.getMaxHealth(), "He has not reached the player, distance " + nemesis.distanceTo(player)
                + ", " + nemesis.nemesisBrain().hunter().activity() + " at " + nemesis.position().subtract(arena.at(0, 0, 0))));
    }

    /** With his feet in deep snow he does not fit below a ceiling two blocks above the ground. */
    @GameTest(template = Arena.TEMPLATE, batch = "deep_snow", timeoutTicks = 900)
    public static void getsThroughDeepSnowBelowACeiling(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.wall(11, 1, 11, 22);
        arena.fill(Blocks.AIR, 11, Arena.FLOOR, 12, 11, Arena.FLOOR + 1, 12);
        helper.setBlock(new BlockPos(11, Arena.FLOOR, 12), Blocks.SNOW.defaultBlockState().setValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS, 5));
        NemesisPlayer nemesis = arena.nemesis(5, 12, SWORD, new ItemStack(Items.STONE_PICKAXE));
        ServerPlayer player = arena.player(18, 12, GameType.SURVIVAL);
        helper.succeedWhen(() -> arena.check(player.getHealth() < player.getMaxHealth(), "He did not get through, position " + nemesis.position().subtract(arena.at(0, 0, 0))));
    }

    /** He falls into it, sinks and has to shovel his way out. */
    @GameTest(template = Arena.TEMPLATE, batch = "powder_snow", timeoutTicks = 900)
    public static void getsOutOfPowderSnow(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.wall(9, 9, 9, 15);
        arena.wall(1, 9, 9, 9);
        arena.wall(1, 15, 9, 15);
        arena.fill(Blocks.AIR, 9, Arena.FLOOR, 12, 9, Arena.FLOOR + 2, 12);
        arena.fill(Blocks.POWDER_SNOW, 7, Arena.FLOOR - 1, 10, 9, Arena.FLOOR - 1, 14);
        arena.fill(Blocks.POWDER_SNOW, 9, Arena.FLOOR, 12, 9, Arena.FLOOR, 12);
        NemesisPlayer nemesis = arena.nemesis(4, 12, SWORD, new ItemStack(Items.IRON_SHOVEL));
        ServerPlayer player = arena.player(18, 12, GameType.SURVIVAL);
        helper.succeedWhen(() -> arena.check(player.getHealth() < player.getMaxHealth(), "He did not get through, position " + nemesis.position().subtract(arena.at(0, 0, 0))));
    }

    private static BlockPos loaded(Arena arena, BlockPos pos) {
        arena.level.getChunkAt(pos);
        return pos;
    }

    @GameTest(template = Arena.TEMPLATE, batch = "digs", timeoutTicks = 900)
    public static void digsHisWayIntoAClosedRoom(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.fill(Blocks.COBBLESTONE, 14, Arena.FLOOR, 9, 20, Arena.FLOOR + 3, 15);
        arena.fill(Blocks.AIR, 15, Arena.FLOOR, 10, 19, Arena.FLOOR + 2, 14);
        NemesisPlayer nemesis = arena.nemesis(4, 12, SWORD, new ItemStack(Items.STONE_PICKAXE));
        ServerPlayer player = arena.player(17.5, 12.5, GameType.SURVIVAL);
        helper.succeedWhen(() -> arena.check(player.getHealth() < player.getMaxHealth(), "He has not reached the player, distance " + nemesis.distanceTo(player)
                + ", " + nemesis.nemesisBrain().hunter().activity() + " at " + nemesis.position().subtract(arena.at(0, 0, 0))));
    }

    @GameTest(template = Arena.TEMPLATE, batch = "climbs", timeoutTicks = 900)
    public static void buildsHisWayUpToAPillar(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.fill(Blocks.OBSIDIAN, 16, Arena.FLOOR, 12, 16, Arena.FLOOR + 6, 12);
        NemesisPlayer nemesis = arena.nemesis(6, 12, SWORD, new ItemStack(Items.COBBLESTONE, 64));
        ServerPlayer player = arena.player(16.5, 12.5, GameType.SURVIVAL);
        arena.move(player, arena.at(16.5, Arena.FLOOR + 7, 12.5));
        helper.succeedWhen(() -> arena.check(player.getHealth() < player.getMaxHealth(), "He has not reached the player, height "
                + (nemesis.getY() - arena.at(0, 0).y) + ", " + nemesis.nemesisBrain().hunter().activity()));
    }

    @GameTest(template = Arena.TEMPLATE, batch = "crosses_lava", timeoutTicks = 900)
    public static void buildsABridgeOverLava(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.fill(Blocks.LAVA, 9, Arena.FLOOR - 1, 1, 13, Arena.FLOOR - 1, 22);
        NemesisPlayer nemesis = arena.nemesis(4, 12, SWORD, new ItemStack(Items.COBBLESTONE, 64));
        ServerPlayer player = arena.player(19, 12, GameType.SURVIVAL);
        helper.onEachTick(() -> arena.check(!nemesis.isInLava(), "He walked into the lava"));
        helper.succeedWhen(() -> arena.check(player.getHealth() < player.getMaxHealth(), "He has not crossed the lava, x = "
                + (nemesis.getX() - arena.at(0, 0).x) + ", " + nemesis.nemesisBrain().hunter().activity()));
    }

    /** Somebody runs around a pillar, as fast as he is. Whoever only runs after him never gets him. */
    @GameTest(template = Arena.TEMPLATE, batch = "around_a_pillar", timeoutTicks = 2400)
    public static void runningAroundAPillarDoesNotHelp(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        double radius = 3.2;
        arena.fill(Blocks.BEDROCK, 11, Arena.FLOOR, 11, 13, Arena.FLOOR + 3, 13);
        ServerPlayer player = arena.player(12.5 + radius, 12.5, GameType.SURVIVAL);
        Arena.toughen(player);
        arena.nemesis(12.5 - radius, 12.5, SWORD);
        int[] clock = {0};
        int[] hits = {0};
        float[] before = {player.getHealth()};
        helper.onEachTick(() -> {
            double angle = ++clock[0] * Rules.SPRINT_SPEED / radius;
            arena.move(player, arena.at(12.5 + Math.cos(angle) * radius, 12.5 + Math.sin(angle) * radius));
            hits[0] += player.getHealth() < before[0] - 0.5F ? 1 : 0;
            before[0] = player.getHealth();
            if (hits[0] >= 5) {
                ProjectNemesis.LOGGER.info("[Measured] Hit somebody who runs around a pillar five times in {} ticks", clock[0]);
                helper.succeed();
            }
            arena.check(clock[0] < 2300, "He has hit him only " + hits[0] + " times");
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "opens_doors", timeoutTicks = 500)
    public static void opensADoor(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.DIGGING.set(false);
        NemesisConfig.BUILDING.set(false);
        arena.wall(11, 1, 11, 22);
        BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.EAST);
        helper.setBlock(new BlockPos(11, Arena.FLOOR, 12), door);
        helper.setBlock(new BlockPos(11, Arena.FLOOR + 1, 12), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        NemesisPlayer nemesis = arena.nemesis(5, 6, SWORD);
        ServerPlayer player = arena.player(18, 16, GameType.SURVIVAL);
        helper.succeedWhen(() -> arena.check(player.getHealth() < player.getMaxHealth(), "He did not come through the door, position "
                + nemesis.position().subtract(arena.at(0, 0, 0))));
    }

    @GameTest(template = Arena.TEMPLATE, batch = "falls", timeoutTicks = 200)
    public static void fallingHurts(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.HUNTING.set(false);
        arena.player(4, 4, GameType.CREATIVE);
        NemesisPlayer nemesis = arena.nemesis(12, 12);
        // Nobody can be hurt in the first three seconds after joining
        helper.startSequence().thenIdle(70).thenExecute(() -> {
            Vec3 high = arena.at(12, 14, 12);
            nemesis.teleportTo(arena.level, high.x, high.y, high.z, 0.0F, 0.0F);
        }).thenIdle(5).thenWaitUntil(() -> {
            arena.check(nemesis.onGround(), "He is still in the air");
            arena.check(nemesis.getHealth() < 14.0F && nemesis.getHealth() > 5.0F, "A fall of 12 blocks left him with " + nemesis.getHealth());
        }).thenSucceed();
    }

    @GameTest(template = Arena.TEMPLATE, batch = "knockback", timeoutTicks = 200)
    public static void hitsPushHimBack(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.HUNTING.set(false);
        ServerPlayer player = arena.player(10, 12, GameType.SURVIVAL);
        NemesisPlayer nemesis = arena.nemesis(12, 12);
        Arena.toughen(nemesis);
        // As long as somebody looks at him he does not take a walk
        helper.onEachTick(() -> nemesis.waitFor(player));
        helper.runAfterDelay(70, () -> {
            double before = nemesis.getX();
            player.setYRot(-90.0F);
            player.setYHeadRot(-90.0F);
            player.setItemInHand(InteractionHand.MAIN_HAND, SWORD.copy());
            player.attack(nemesis);
            helper.runAfterDelay(12, () -> {
                double pushed = nemesis.getX() - before;
                ProjectNemesis.LOGGER.info("[Measured] Pushed {} blocks by a normal hit", pushed);
                arena.check(pushed > 0.7 && pushed < 4.0, "He was pushed " + pushed + " blocks");
                helper.succeed();
            });
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "picks_up", timeoutTicks = 300)
    public static void takesWhatHelpsHimAndLeavesTheRest(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.player(2, 2, GameType.CREATIVE);
        NemesisPlayer nemesis = arena.nemesis(16, 16, new ItemStack(Items.STONE_SWORD));
        Vec3 near = arena.at(19, 16);
        for (ItemStack stack : new ItemStack[]{new ItemStack(Items.DIAMOND_SWORD), new ItemStack(Items.IRON_CHESTPLATE), new ItemStack(Items.POPPY)}) {
            arena.level.addFreshEntity(new ItemEntity(arena.level, near.x, near.y, near.z, stack, 0.0, 0.0, 0.0));
        }
        helper.succeedWhen(() -> {
            arena.check(nemesis.getInventory().countItem(Items.DIAMOND_SWORD) == 1, "He left the sword");
            arena.check(nemesis.getArmorValue() == 6, "He does not wear the chestplate");
            arena.check(nemesis.getInventory().countItem(Items.POPPY) == 0, "He took the flower");
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "eats", timeoutTicks = 300)
    public static void eatsWhenHeIsHungry(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.player(2, 2, GameType.CREATIVE);
        NemesisPlayer nemesis = arena.nemesis(16, 16, SWORD, new ItemStack(Items.BREAD, 5));
        nemesis.getFoodData().setFoodLevel(8);
        helper.succeedWhen(() -> arena.check(nemesis.getFoodData().getFoodLevel() >= 15, "He is still hungry: " + nemesis.getFoodData().getFoodLevel()));
    }
}

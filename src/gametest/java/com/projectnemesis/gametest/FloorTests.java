package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Order;
import com.projectnemesis.squad.Squad;
import com.projectnemesis.squad.Squads;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/** Everything people build floors of. He has to get along on all of them: run, hunt, follow and fight. */
@GameTestHolder(FloorTests.NAMESPACE)
public final class FloorTests {
    static final String NAMESPACE = ProjectNemesis.MOD_ID + "_floors";

    private interface Floor {
        void lay(Arena arena, int x, int z, RandomSource random);
    }

    private FloorTests() {
    }

    private static Floor of(BlockState state) {
        return (arena, x, z, random) -> set(arena, x, 2, z, state);
    }

    private static Floor ground(BlockState state) {
        return (arena, x, z, random) -> set(arena, x, 1, z, state);
    }

    /** Here it matters where the small things are, so there are several layouts. */
    private static final Set<String> SCATTERED = Set.of("slabs_on_blocks", "slabs_and_blocks", "slabs_here_and_there", "carpets_on_fences", "stairs_mixed", "trapdoors_open", "tables",
            "panes", "cobwebs", "furniture");

    private static Floor elsewhere(Floor floor, int layout) {
        return (arena, x, z, random) -> floor.lay(arena, x, z, RandomSource.create(Mth.getSeed(x, layout, z)));
    }

    /** So much higher than the floor of the arena everything is built. */
    private static int lift;

    private static void set(Arena arena, int x, int y, int z, BlockState state) {
        arena.level.setBlock(arena.helper.absolutePos(new BlockPos(x, y + lift, z)), state, 2 | 16);
    }

    private static Map<String, Floor> floors() {
        BlockState slab = Blocks.STONE_SLAB.defaultBlockState();
        BlockState carpet = Blocks.RED_CARPET.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        Map<String, Floor> floors = new LinkedHashMap<>();
        floors.put("plain", (arena, x, z, random) -> { });
        floors.put("slabs", of(slab));
        floors.put("top_slabs", of(slab.setValue(BlockStateProperties.SLAB_TYPE, SlabType.TOP)));
        floors.put("carpets", of(carpet));
        floors.put("carpets_on_slabs", (arena, x, z, random) -> {
            set(arena, x, 2, z, slab);
            set(arena, x, 3, z, carpet);
        });
        floors.put("stairs", of(Blocks.OAK_STAIRS.defaultBlockState()));
        floors.put("stairs_mixed", (arena, x, z, random) -> set(arena, x, 2, z, Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.from2DDataValue(random.nextInt(4)))));
        floors.put("slabs_here_and_there", (arena, x, z, random) -> {
            if (random.nextInt(3) == 0) {
                set(arena, x, 2, z, slab);
            }
        });
        floors.put("carpets_here_and_there", (arena, x, z, random) -> {
            if (random.nextInt(3) == 0) {
                set(arena, x, 2, z, carpet);
            }
        });
        floors.put("slabs_and_blocks", (arena, x, z, random) -> set(arena, x, 2, z, random.nextBoolean() ? slab : stone));
        floors.put("slabs_on_blocks", (arena, x, z, random) -> {
            if (random.nextInt(5) == 0) {
                set(arena, x, 2, z, stone);
                set(arena, x, 3, z, slab);
            }
        });
        floors.put("carpets_on_fences", (arena, x, z, random) -> {
            if (random.nextInt(6) == 0) {
                set(arena, x, 2, z, Blocks.OAK_FENCE.defaultBlockState());
                set(arena, x, 3, z, carpet);
            }
        });
        for (int layers = 1; layers <= 7; layers += 2) {
            floors.put("snow_" + layers, of(Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, layers)));
        }
        floors.put("dirt_path", ground(Blocks.DIRT_PATH.defaultBlockState()));
        floors.put("farmland", ground(Blocks.FARMLAND.defaultBlockState()));
        floors.put("soul_sand", ground(Blocks.SOUL_SAND.defaultBlockState()));
        floors.put("honey", ground(Blocks.HONEY_BLOCK.defaultBlockState()));
        floors.put("slime", ground(Blocks.SLIME_BLOCK.defaultBlockState()));
        floors.put("trapdoors", of(Blocks.OAK_TRAPDOOR.defaultBlockState()));
        floors.put("trapdoors_top", of(Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(BlockStateProperties.HALF, Half.TOP)));
        floors.put("trapdoors_open", (arena, x, z, random) -> {
            if (random.nextInt(4) == 0) {
                set(arena, x, 2, z, Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(BlockStateProperties.OPEN, true));
            }
        });
        floors.put("rails", of(Blocks.RAIL.defaultBlockState()));
        floors.put("repeaters", of(Blocks.REPEATER.defaultBlockState()));
        floors.put("detectors", of(Blocks.DAYLIGHT_DETECTOR.defaultBlockState()));
        floors.put("tables", (arena, x, z, random) -> {
            if (random.nextInt(4) == 0) {
                set(arena, x, 2, z, Blocks.ENCHANTING_TABLE.defaultBlockState());
            }
        });
        floors.put("beds", of(Blocks.RED_BED.defaultBlockState()));
        floors.put("chests", of(Blocks.CHEST.defaultBlockState()));
        floors.put("leaves", of(Blocks.OAK_LEAVES.defaultBlockState().setValue(BlockStateProperties.PERSISTENT, true)));
        floors.put("panes", (arena, x, z, random) -> {
            if (random.nextInt(5) == 0) {
                set(arena, x, 2, z, Blocks.GLASS_PANE.defaultBlockState());
            }
        });
        floors.put("cobwebs", (arena, x, z, random) -> {
            if (random.nextInt(6) == 0) {
                set(arena, x, 2, z, Blocks.COBWEB.defaultBlockState());
            }
        });
        floors.put("lily_pads", (arena, x, z, random) -> {
            set(arena, x, 1, z, Blocks.WATER.defaultBlockState());
            set(arena, x, 2, z, Blocks.LILY_PAD.defaultBlockState());
        });
        floors.put("low_ceiling_on_slabs", (arena, x, z, random) -> {
            set(arena, x, 2, z, slab);
            set(arena, x, 5, z, stone);
        });
        floors.put("furniture", (arena, x, z, random) -> {
            switch (random.nextInt(9)) {
                case 0 -> set(arena, x, 2, z, slab);
                case 1, 2, 3 -> set(arena, x, 2, z, carpet);
                case 4 -> set(arena, x, 2, z, Blocks.OAK_STAIRS.defaultBlockState());
                case 5 -> set(arena, x, 2, z, Blocks.FLOWER_POT.defaultBlockState());
                default -> { }
            }
        });
        return floors;
    }

    @GameTestGenerator
    public static Collection<TestFunction> all() {
        List<TestFunction> tests = new ArrayList<>();
        floors().forEach((name, floor) -> {
            tests.add(test("hunts_on_" + name, 700, helper -> hunts(helper, name, floor)));
            tests.add(test("fights_on_" + name, 2600, helper -> fights(helper, name, floor)));
            tests.add(test("follows_on_" + name, 700, helper -> follows(helper, name, floor)));
            tests.add(test("climbs_from_" + name, 900, helper -> climbs(helper, name, floor)));
            if (!name.equals("chests")) {
                // Nobody loses his things only because one of them was in a hurry, so chests are the only floor he does not dig through
                tests.add(test("digs_through_" + name, 900, helper -> digs(helper, name, floor)));
            }
            for (int layout = 1; layout <= 3 && SCATTERED.contains(name); layout++) {
                Floor other = elsewhere(floor, layout);
                tests.add(test("hunts_on_" + name + "_" + layout, 700, helper -> hunts(helper, name, other)));
                tests.add(test("follows_on_" + name + "_" + layout, 700, helper -> follows(helper, name, other)));
                tests.add(test("climbs_from_" + name + "_" + layout, 900, helper -> climbs(helper, name, other)));
            }
        });
        // He never walks exactly the same way twice, and at a ladder every inch matters
        for (int round = 1; round <= 3; round++) {
            for (String way : new String[]{"stairs", "slab_steps", "ladder", "ladder_and_trapdoor", "ladder_and_high_trapdoor", "ladder_and_open_trapdoor"}) {
                tests.add(test("house_hunts_" + way + "_" + round, 900, helper -> house(helper, way, false, false)));
                tests.add(test("house_follows_" + way + "_" + round, 900, helper -> house(helper, way, true, false)));
                tests.add(test("house_leaves_" + way + "_" + round, 900, helper -> house(helper, way, true, true)));
            }
        }
        return tests;
    }

    private static TestFunction test(String name, int ticks, java.util.function.Consumer<GameTestHelper> body) {
        return new TestFunction("floor_" + name, "floortests." + name, NAMESPACE + ":" + Arena.TEMPLATE, ticks, 0L, true, body);
    }

    private static Arena prepare(GameTestHelper helper, Floor floor) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.MIN_RETURN.set(600);
        lay(arena, floor, 0, 1, 1, 22, 22);
        return arena;
    }

    private static void lay(Arena arena, Floor floor, int height, int fromX, int fromZ, int toX, int toZ) {
        RandomSource random = RandomSource.create(7);
        lift = height;
        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                floor.lay(arena, x, z, random);
            }
        }
        lift = 0;
    }

    private static final ItemStack[] EQUIPPED = Stream.concat(Stream.of(Duels.IRON), Stream.of(new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.COBBLESTONE, 64),
            new ItemStack(Items.IRON_AXE))).toArray(ItemStack[]::new);

    private static void waitForHit(GameTestHelper helper, Arena arena, ServerPlayer prey, NemesisPlayer body, String what, String name, int limit) {
        int[] clock = {0};
        int[] stuck = {0};
        helper.onEachTick(() -> {
            clock[0]++;
            stuck[0] = Math.max(stuck[0], body.nemesisBrain().hunter().stuck());
            if (prey.getHealth() < 995.0F || clock[0] >= limit) {
                finish(helper, what, name, prey.getHealth() < 995.0F, clock[0], where(arena, body) + ", stuck for " + stuck[0]);
            }
        });
    }

    /** Somebody stands on a tower that cannot be dug away, so he has to build. */
    private static void climbs(GameTestHelper helper, String name, Floor floor) {
        Arena arena = prepare(helper, floor);
        arena.fill(Blocks.BEDROCK, 15, 2, 11, 17, 7, 13);
        ServerPlayer prey = arena.player(16, 12, GameType.SURVIVAL);
        prey.moveTo(arena.at(16.5, 8.0, 12.5));
        Arena.toughen(prey);
        NemesisPlayer body = arena.nemesis(arena.at(5, 4.0, 12), EQUIPPED);
        waitForHit(helper, arena, prey, body, "climbs from", name, 800);
    }

    /** Somebody sits in a cellar with walls of bedrock, and the floor lies on its ceiling. */
    private static void digs(GameTestHelper helper, String name, Floor floor) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.MIN_RETURN.set(600);
        arena.fill(Blocks.BEDROCK, 3, 2, 5, 20, 5, 19);
        arena.fill(Blocks.AIR, 4, 2, 6, 19, 4, 18);
        arena.fill(Blocks.STONE, 4, 5, 6, 19, 5, 18);
        lay(arena, floor, 4, 4, 6, 19, 18);
        ServerPlayer prey = arena.player(12, 12, GameType.SURVIVAL);
        Arena.toughen(prey);
        NemesisPlayer body = arena.nemesis(arena.at(7.5, 8.0, 12.5), EQUIPPED);
        waitForHit(helper, arena, prey, body, "digs through", name, 800);
    }

    /**
     * A house with two storeys, carpets and some furniture. Somebody is upstairs at the other end.
     *
     * @param follows he is a bodyguard, so he breaks nothing
     * @param leaves  he is upstairs, and the one he follows waits outside
     */
    private static void house(GameTestHelper helper, String way, boolean follows, boolean leaves) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.MIN_RETURN.set(600);
        arena.fill(Blocks.STONE_BRICKS, 9, 2, 5, 21, 9, 19);
        arena.fill(Blocks.AIR, 10, 2, 6, 20, 4, 18);
        arena.fill(Blocks.AIR, 10, 6, 6, 20, 8, 18);
        arena.fill(Blocks.RED_CARPET, 10, 2, 8, 20, 2, 18);
        arena.fill(Blocks.BLUE_CARPET, 10, 6, 8, 20, 6, 18);
        BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        arena.fill(Blocks.AIR, 9, 2, 12, 10, 3, 12);
        set(arena, 9, 2, 12, door);
        set(arena, 9, 3, 12, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
        set(arena, 14, 2, 14, Blocks.CRAFTING_TABLE.defaultBlockState());
        set(arena, 15, 2, 14, Blocks.STONE_SLAB.defaultBlockState());
        set(arena, 16, 6, 14, Blocks.CHEST.defaultBlockState());
        set(arena, 15, 6, 13, Blocks.STONE_SLAB.defaultBlockState());
        BlockState slab = Blocks.STONE_SLAB.defaultBlockState();
        switch (way) {
            case "stairs" -> {
                arena.fill(Blocks.AIR, 11, 5, 7, 14, 5, 7);
                for (int i = 0; i < 4; i++) {
                    set(arena, 12 + i, 2 + i, 7, Blocks.OAK_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
                }
            }
            case "slab_steps" -> {
                arena.fill(Blocks.AIR, 11, 5, 7, 17, 5, 7);
                for (int i = 0; i < 8; i++) {
                    set(arena, 11 + i, 2 + i / 2, 7, i % 2 == 0 ? slab : slab.setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE));
                }
            }
            default -> {
                set(arena, 20, 6, 12, Blocks.AIR.defaultBlockState());
                for (int y = 2; y <= 5; y++) {
                    set(arena, 20, y, 12, Blocks.LADDER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
                }
                // The lid lies on the floor, or is a part of it. It opens to the east, away from the room.
                BlockState lid = Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST);
                switch (way) {
                    case "ladder_and_trapdoor" -> set(arena, 20, 6, 12, lid);
                    case "ladder_and_open_trapdoor" -> set(arena, 20, 6, 12, lid.setValue(BlockStateProperties.OPEN, true));
                    case "ladder_and_high_trapdoor" -> set(arena, 20, 5, 12, lid.setValue(BlockStateProperties.HALF, Half.TOP));
                    default -> { }
                }
            }
        }
        ServerPlayer other = arena.player(17, 17, follows ? GameType.CREATIVE : GameType.SURVIVAL);
        arena.move(other, leaves ? arena.at(3.5, 2.0, 12.5) : arena.at(17.5, 6.1, 17.5));
        NemesisPlayer body = arena.nemesis(leaves ? arena.at(17.5, 6.1, 17.5) : arena.at(4.5, 2.0, 12.5), EQUIPPED);
        if (!follows) {
            Arena.toughen(other);
            waitForHit(helper, arena, other, body, "hunts in a house with", way, 800);
            return;
        }
        NemesisConfig.GUARDS_CATCH_UP.set(false);
        SquadTests.squads(arena).command(Group.ALL, Order.about(Duty.GUARD, other));
        int[] clock = {0};
        helper.onEachTick(() -> {
            boolean there = body.distanceTo(other) < 5.0F && Math.abs(body.getY() - other.getY()) < 1.0;
            if (++clock[0] >= 800 || there) {
                NemesisConfig.GUARDS_CATCH_UP.set(true);
                finish(helper, leaves ? "leaves a house with" : "follows in a house with", way, there, clock[0], where(arena, body));
            }
        });
    }

    private static String where(Arena arena, NemesisPlayer body) {
        Vec3 place = body.position().subtract(arena.at(0, 0, 0));
        return String.format(java.util.Locale.ROOT, "%.2f %.2f %.2f %s", place.x, place.y, place.z, SquadTests.state(body));
    }

    /** Writes down how long it took. */
    private static void finish(GameTestHelper helper, String what, String floor, boolean done, int ticks, String where) {
        ProjectNemesis.LOGGER.info("[Floor] {} {}: {}", what, floor, done ? "after " + ticks : "NO, " + where);
        helper.assertTrue(done, "He does not get along here, " + what + " " + floor + ": " + where);
        helper.succeed();
    }

    /** Somebody stands at the other side and waits. */
    private static void hunts(GameTestHelper helper, String name, Floor floor) {
        Arena arena = prepare(helper, floor);
        ServerPlayer prey = arena.player(20, 12, GameType.SURVIVAL);
        prey.moveTo(arena.at(20, 4.0, 12));
        Arena.toughen(prey);
        NemesisPlayer body = arena.nemesis(arena.at(3, 4.0, 12), Duels.IRON);
        waitForHit(helper, arena, prey, body, "hunts on", name, 600);
    }

    private static void fights(GameTestHelper helper, String name, Floor floor) {
        Arena arena = prepare(helper, floor);
        arena.player(2, 2, GameType.CREATIVE);
        Squads squads = SquadTests.squads(arena);
        NemesisPlayer one = arena.nemesis(arena.at(3, 4.0, 12), Duels.IRON);
        NemesisPlayer two = arena.nemesis(arena.at(20, 4.0, 12), Duels.IRON);
        Squad red = squads.create();
        Squad blue = squads.create();
        squads.join(one.rival(), red);
        squads.join(two.rival(), blue);
        squads.command(Group.ALL, Order.of(Duty.BATTLE));
        int[] clock = {0};
        helper.onEachTick(() -> {
            clock[0]++;
            boolean over = one.isDeadOrDying() || two.isDeadOrDying();
            if (over || clock[0] >= 2400) {
                finish(helper, "fights on", name, over, clock[0], where(arena, one) + "; " + where(arena, two));
            }
        });
    }

    private static void follows(GameTestHelper helper, String name, Floor floor) {
        Arena arena = prepare(helper, floor);
        ServerPlayer ward = arena.player(3, 12, GameType.CREATIVE);
        NemesisPlayer body = arena.nemesis(arena.at(5, 4.0, 12), Duels.IRON);
        SquadTests.squads(arena).command(Group.ALL, Order.about(Duty.GUARD, ward));
        int[] clock = {0};
        helper.onEachTick(() -> {
            if (++clock[0] == 40) {
                Vec3 place = arena.at(20, 12);
                ward.absMoveTo(place.x, place.y + 1.0, place.z, 0.0F, 0.0F);
                ward.setOnGround(true);
                arena.level.getChunkSource().move(ward);
            }
            boolean there = clock[0] > 40 && body.distanceTo(ward) < 5.0F;
            if (there || clock[0] >= 600) {
                finish(helper, "follows on", name, there, clock[0] - 40, where(arena, body));
            }
        });
    }
}

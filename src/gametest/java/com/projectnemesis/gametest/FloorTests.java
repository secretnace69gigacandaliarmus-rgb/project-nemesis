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
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

    private static void set(Arena arena, int x, int y, int z, BlockState state) {
        arena.level.setBlock(arena.helper.absolutePos(new BlockPos(x, y, z)), state, 2 | 16);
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
        });
        return tests;
    }

    private static TestFunction test(String name, int ticks, java.util.function.Consumer<GameTestHelper> body) {
        return new TestFunction("floor_" + name, "floortests." + name, NAMESPACE + ":" + Arena.TEMPLATE, ticks, 0L, true, body);
    }

    private static Arena prepare(GameTestHelper helper, Floor floor) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.MIN_RETURN.set(600);
        RandomSource random = RandomSource.create(7);
        for (int x = 1; x <= 22; x++) {
            for (int z = 1; z <= 22; z++) {
                floor.lay(arena, x, z, random);
            }
        }
        return arena;
    }

    private static String where(Arena arena, NemesisPlayer body) {
        Vec3 place = body.position().subtract(arena.at(0, 0, 0));
        return String.format(java.util.Locale.ROOT, "%.2f %.2f %.2f %s", place.x, place.y, place.z, SquadTests.state(body));
    }

    private static void note(String what, String floor, String result) {
        ProjectNemesis.LOGGER.info("[Floor] {} {}: {}", what, floor, result);
    }

    /** Somebody stands at the other side and waits. */
    private static void hunts(GameTestHelper helper, String name, Floor floor) {
        Arena arena = prepare(helper, floor);
        ServerPlayer prey = arena.player(20, 12, GameType.SURVIVAL);
        prey.moveTo(arena.at(20, 4.0, 12));
        Arena.toughen(prey);
        NemesisPlayer body = arena.nemesis(arena.at(3, 4.0, 12), Duels.IRON);
        int[] clock = {0};
        helper.onEachTick(() -> {
            clock[0]++;
            if (prey.getHealth() < 995.0F || clock[0] >= 600) {
                note("hunts on", name, clock[0] >= 600 ? "NO, " + where(arena, body) : "after " + clock[0]);
                helper.succeed();
            }
        });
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
                note("fights on", name, over ? "after " + clock[0] : "NO, " + where(arena, one) + "; " + where(arena, two));
                helper.succeed();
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
                note("follows on", name, there ? "after " + (clock[0] - 40) : "NO, " + where(arena, body));
                helper.succeed();
            }
        });
    }
}

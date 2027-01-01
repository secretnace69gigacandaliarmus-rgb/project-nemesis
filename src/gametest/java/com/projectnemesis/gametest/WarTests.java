package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.hunt.Hunter;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Match;
import com.projectnemesis.squad.Order;
import com.projectnemesis.squad.Squad;
import com.projectnemesis.squad.Squads;
import com.projectnemesis.squad.Treasure;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Two teams, each with a treasure of its own, for some minutes. Writes down who did what. */
@GameTestHolder(WarTests.NAMESPACE)
public final class WarTests {
    static final String NAMESPACE = ProjectNemesis.MOD_ID + "_war";
    private static final int TICKS = 20 * 180;

    private WarTests() {
    }

    @GameTestGenerator
    public static Collection<TestFunction> all() {
        List<TestFunction> tests = new ArrayList<>();
        for (int each : new int[]{1, 2, 3, 5}) {
            for (boolean game : new boolean[]{true, false}) {
                for (boolean base : new boolean[]{true, false}) {
                    String name = (game ? "game_" : "orders_") + each + (base ? "_with_base" : "_without_base");
                    tests.add(new TestFunction("war_" + name, "wartests." + name, NAMESPACE + ":" + Arena.TEMPLATE, TICKS + 400, 0L, true,
                            helper -> war(helper, each, game, base, false)));
                }
            }
        }
        for (int each : new int[]{1, 3}) {
            String name = "game_" + each + "_in_rooms";
            tests.add(new TestFunction("war_" + name, "wartests." + name, NAMESPACE + ":" + Arena.TEMPLATE, TICKS + 400, 0L, true, helper -> war(helper, each, true, true, true)));
        }
        return tests;
    }

    /** A room with a door, a carpet, slabs and a table around the treasure. */
    private static void room(Arena arena, BlockPos middle) {
        for (BlockPos pos : BlockPos.betweenClosed(middle.offset(-5, -1, -5), middle.offset(5, 3, 5))) {
            int dx = Math.abs(pos.getX() - middle.getX());
            int dz = Math.abs(pos.getZ() - middle.getZ());
            int y = pos.getY() - middle.getY();
            boolean door = dz == 0 && y >= 0 && y < 2 && dx == 5;
            boolean wall = y < 0 || y == 3 || (dx == 5 || dz == 5) && !door;
            BlockState state = wall ? Blocks.STONE_BRICKS.defaultBlockState() : Blocks.AIR.defaultBlockState();
            if (!wall && !door && y == 0) {
                // Not behind the doors: nobody gets up a slab while his head is below a door frame
                state = dx == 4 && dz > 0 || dz == 4 ? Blocks.STONE_SLAB.defaultBlockState() : Blocks.RED_CARPET.defaultBlockState();
            }
            arena.level.setBlock(pos, state, 2 | 16);
        }
    }

    private static void war(GameTestHelper helper, int each, boolean game, boolean base, boolean rooms) {
        Arena arena = Arena.enter(helper);
        arena.player(2, 2, GameType.CREATIVE);
        arena.loadAround(arena.outside(0, 0), 7);
        Squads squads = SquadTests.squads(arena);
        Squad[] teams = {squads.create(), squads.create()};
        Treasure[] treasures = new Treasure[2];
        List<NemesisPlayer> first = new ArrayList<>();
        for (int side = 0; side < 2; side++) {
            BlockPos pos = BlockPos.containing(arena.outside(side * 50 - 25, 0));
            if (rooms) {
                room(arena, pos);
            }
            arena.level.setBlockAndUpdate(pos, side == 0 ? Blocks.GOLD_BLOCK.defaultBlockState() : Blocks.DIAMOND_BLOCK.defaultBlockState());
            treasures[side] = squads.treasures().mark(arena.level, pos, null, teams[side]);
            if (base) {
                squads.base(teams[side], GlobalPos.of(arena.level.dimension(), pos.offset(side * 10 - 5, 0, 3)));
            }
            for (int i = 0; i < each; i++) {
                NemesisPlayer body = arena.nemesis(arena.outside(side * 50 - 25, 4 + i * 2), Duels.IRON);
                squads.join(body.rival(), teams[side]);
                first.add(body);
            }
        }
        if (game) {
            Component problem = Match.start(squads, new Match.Rules(Match.Mode.TREASURE, 0, 0, true, Group.ALL, "", false), null);
            arena.check(problem == null, "The game does not start");
        } else {
            squads.command(Group.ALL, Order.of(Duty.STEAL));
        }
        int[] clock = {0};
        int[] taken = {0, 0};
        int[] stolen = {0, 0};
        int[] fighting = {0};
        int[] bodies = {0};
        int[] stuck = {0};
        Treasure.State[] before = {Treasure.State.HOME, Treasure.State.HOME};
        int[] owner = {treasures[0].squad(), treasures[1].squad()};
        Map<String, Integer> doing = new TreeMap<>();
        helper.onEachTick(() -> {
            clock[0]++;
            for (int i = 0; i < 2; i++) {
                if (before[i] == Treasure.State.HOME && treasures[i].state() == Treasure.State.CARRIED) {
                    taken[i]++;
                }
                if (treasures[i].squad() != owner[i]) {
                    owner[i] = treasures[i].squad();
                    stolen[i]++;
                }
                before[i] = treasures[i].state();
            }
            for (NemesisPlayer body : squads.rivals().bodies()) {
                Hunter.Activity activity = body.nemesisBrain().hunter().activity();
                fighting[0] += activity == Hunter.Activity.FIGHTING ? 1 : 0;
                bodies[0]++;
                int now = body.nemesisBrain().hunter().stuck();
                stuck[0] += now > 0 && body.tickCount % 20 == 0 ? 1 : 0;
                if (now == 120) {
                    Vec3 place = body.position().subtract(arena.outside(0, 0));
                    ProjectNemesis.LOGGER.info("[War]   stuck at {} {} {}: {} {}", place.x, body.getY(), place.z, SquadTests.state(body), body.nemesisBrain().mission().role());
                }
                doing.merge(activity.name(), 1, Integer::sum);
            }
            if (clock[0] % 200 == 0) {
                StringBuilder line = new StringBuilder();
                for (NemesisPlayer body : squads.rivals().bodies()) {
                    Vec3 place = body.position().subtract(arena.outside(0, 0));
                    line.append(String.format(Locale.ROOT, " [%d %s %.0f/%.0f %.0f]", body.rival().squad(), body.nemesisBrain().hunter().activity(), place.x, place.z, body.getHealth()));
                }
                ProjectNemesis.LOGGER.info("[War]   {} s: {} {}{}", clock[0] / 20, treasures[0].state(), treasures[1].state(), line);
            }
            if (clock[0] >= TICKS) {
                int deaths = squads.rivals().all().stream().mapToInt(rival -> rival.deaths()).sum();
                ProjectNemesis.LOGGER.info("[War] {} against {}, {}, {}: taken {} and {}, new owner {} and {}, points {}, {} deaths, fighting {} % of the time, stuck {} s, {}", each, each,
                        (rooms ? "in rooms, " : "") + (game ? "game" : "orders"), base ? "bases" : "no bases", taken[0], taken[1], stolen[0], stolen[1], game && squads.match() != null ? squads.match().pointsText() : "-",
                        deaths, Math.round(fighting[0] * 100.0F / Math.max(1, bodies[0])), stuck[0], doing);
                squads.stopMatch();
                helper.succeed();
            }
        });
    }
}

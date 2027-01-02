package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.hunt.Hunter;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Match;
import com.projectnemesis.squad.Squad;
import com.projectnemesis.squad.Squads;
import com.projectnemesis.squad.Treasure;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Treasure games in a normal world with hills, trees, water and caves, with the treasures on the ground, high up or deep down.
 * Writes down who got stuck and where: {@code ./gradlew runGameTestServer -Psuite=wildwar -Pwild=12}
 */
@GameTestHolder(WildWarTests.NAMESPACE)
public final class WildWarTests {
    static final String NAMESPACE = ProjectNemesis.MOD_ID + "_wildwar";
    private static final int GAMES = 8;
    private static final int TICKS = 20 * 240;
    private static final int APART = 64;
    private static final int EACH = 3;
    private static final ItemStack[] GEAR = Stream.concat(Stream.of(Duels.IRON), Stream.of(new ItemStack(Items.COOKED_BEEF, 16), new ItemStack(Items.IRON_PICKAXE),
            new ItemStack(Items.IRON_SHOVEL), new ItemStack(Items.COBBLESTONE, 64))).toArray(ItemStack[]::new);

    private enum Place {
        GROUND, TOWER, PIT, CELLAR;

        /** Prepares the land and returns where the treasure goes. */
        private BlockPos build(Arena arena, BlockPos land) {
            switch (this) {
                case TOWER -> {
                    fill(arena, Blocks.OAK_LOG, land, land.above(9));
                    return land.above(10);
                }
                case PIT -> {
                    fill(arena, Blocks.AIR, land.below(9), land.offset(1, 0, 1));
                    return land.below(9);
                }
                case CELLAR -> {
                    BlockPos floor = land.below(14);
                    fill(arena, Blocks.STONE_BRICKS, floor.offset(-2, -1, -2), floor.offset(2, 3, 2));
                    fill(arena, Blocks.AIR, floor.offset(-1, 0, -1), floor.offset(1, 2, 1));
                    return floor;
                }
                default -> {
                    return land;
                }
            }
        }

        private static void fill(Arena arena, Block block, BlockPos from, BlockPos to) {
            BlockPos.betweenClosed(from, to).forEach(pos -> arena.level.setBlock(pos, block.defaultBlockState(), 2 | 16));
        }
    }

    private WildWarTests() {
    }

    @GameTestGenerator
    public static Collection<TestFunction> all() {
        List<TestFunction> tests = new ArrayList<>();
        for (int i = 0; i < GAMES; i++) {
            int number = i;
            tests.add(new TestFunction("wildwar_" + i, "wildwartests.game_" + i, NAMESPACE + ":" + Arena.TEMPLATE, TICKS + 400, 0L, true, helper -> play(helper, number)));
        }
        return tests;
    }

    private static void play(GameTestHelper helper, int number) {
        Arena arena = Arena.enter(helper);
        arena.server().getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(true, arena.server());
        Random random = new Random(Integer.getInteger("projectnemesis.places", 12) * 100L + number);
        int x = random.nextInt(12_000) - 6000;
        int z = random.nextInt(12_000) - 6000;
        double angle = random.nextDouble() * Math.PI * 2.0;
        arena.loadAround(new Vec3(x, 0.0, z), 5);
        arena.move(arena.player(2, 2, GameType.SPECTATOR), new Vec3(x, 200.0, z));
        Squads squads = SquadTests.squads(arena);
        Squad[] teams = {squads.create(), squads.create()};
        Treasure[] treasures = new Treasure[2];
        Place[] places = {Place.values()[number % 4], Place.values()[(number / 2 + 1) % 4]};
        for (int side = 0; side < 2; side++) {
            int away = (side * 2 - 1) * APART / 2;
            BlockPos land = arena.land(x + (int) (Math.cos(angle) * away), z + (int) (Math.sin(angle) * away), 2.0);
            BlockPos spot = places[side].build(arena, land);
            arena.level.setBlockAndUpdate(spot, side == 0 ? Blocks.GOLD_BLOCK.defaultBlockState() : Blocks.DIAMOND_BLOCK.defaultBlockState());
            treasures[side] = squads.treasures().mark(arena.level, spot, null, teams[side]);
            BlockPos base = arena.land(land.getX() + 5, land.getZ() + 5, 1.0);
            squads.base(teams[side], GlobalPos.of(arena.level.dimension(), base));
            for (int i = 0; i < EACH; i++) {
                squads.join(arena.nemesis(Vec3.atBottomCenterOf(base), GEAR).rival(), teams[side]);
            }
        }
        Component problem = Match.start(squads, new Match.Rules(Match.Mode.TREASURE, 0, 0, true, Group.ALL, "", false), null);
        arena.check(problem == null, "The game does not start");
        String name = String.format(Locale.ROOT, "game %d at %d %d, %s and %s", number, x, z, places[0], places[1]);
        Stalls stalls = new Stalls(name);
        int[] clock = {0};
        int[] taken = {0, 0};
        int[] fighting = {0};
        int[] bodies = {0};
        Treasure.State[] before = {Treasure.State.HOME, Treasure.State.HOME};
        Map<String, Integer> doing = new TreeMap<>();
        helper.onEachTick(() -> {
            clock[0]++;
            stalls.look(squads.rivals().bodies());
            for (int i = 0; i < 2; i++) {
                taken[i] += before[i] == Treasure.State.HOME && treasures[i].state() == Treasure.State.CARRIED ? 1 : 0;
                before[i] = treasures[i].state();
            }
            for (NemesisPlayer body : squads.rivals().bodies()) {
                Hunter.Activity activity = body.nemesisBrain().hunter().activity();
                fighting[0] += activity == Hunter.Activity.FIGHTING ? 1 : 0;
                bodies[0]++;
                doing.merge(activity.name(), 1, Integer::sum);
            }
            if (clock[0] >= TICKS) {
                int deaths = squads.rivals().all().stream().mapToInt(rival -> rival.deaths()).sum();
                ProjectNemesis.LOGGER.info("[WildWar] {}: taken {} and {}, points {}, {} deaths, fighting {} % of the time, stalled {} s at {} places, {}", name, taken[0], taken[1],
                        squads.match() == null ? "-" : squads.match().pointsText(), deaths, Math.round(fighting[0] * 100.0F / Math.max(1, bodies[0])), stalls.seconds(), stalls.count(), doing);
                squads.stopMatch();
                helper.succeed();
            }
        });
    }
}

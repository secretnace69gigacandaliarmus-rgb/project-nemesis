package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Order;
import com.projectnemesis.squad.Squads;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Repeats a few situations many times and writes down what happens. Nothing can fail here, it is for whoever works on the
 * mod: {@code ./gradlew runGameTestServer -Pmeasure}
 */
@GameTestHolder(MeasureTests.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class MeasureTests {
    static final String NAMESPACE = ProjectNemesis.MOD_ID + "_measure";
    private static final int LONG = 200_000;

    private MeasureTests() {
    }

    private static void log(String text, Object... args) {
        ProjectNemesis.LOGGER.info("[Measured] " + String.format(Locale.ROOT, text, args));
    }

    /** One situation, again and again. */
    private abstract static class Rounds {
        final Arena arena;
        private final int rounds;
        private final int limit;
        private int round = -1;
        int clock;
        final List<String> trace = new ArrayList<>();

        Rounds(Arena arena, int rounds, int limit) {
            this.arena = arena;
            this.rounds = rounds;
            this.limit = limit;
        }

        abstract void begin(int round);

        /** @return the result, or null while it goes on */
        abstract String look();

        abstract void summary();

        void tick(GameTestHelper helper) {
            if (this.round < 0) {
                this.next(helper);
                return;
            }
            String result = this.look();
            this.clock++;
            if (result != null || this.clock > this.limit) {
                log("round %d: %s after %.1f s", this.round, result == null ? "NOTHING" : result, this.clock / 20.0);
                if (result == null) {
                    this.trace.forEach(line -> log("    %s", line));
                }
                this.next(helper);
            }
        }

        private void next(GameTestHelper helper) {
            this.round++;
            this.clock = 0;
            this.trace.clear();
            if (this.round >= this.rounds) {
                this.summary();
                helper.succeed();
                return;
            }
            Arena.enter(helper);
            this.begin(this.round);
        }
    }

    private static String keys(Arena arena, NemesisPlayer body) {
        Vec3 place = body.position().subtract(arena.at(0, 0));
        return String.format(Locale.ROOT, "%s [%.1f %.1f %.1f] health %.0f food %d %s%s", body.getGameProfile().getName(), place.x, place.y, place.z, body.getHealth(),
                body.getFoodData().getFoodLevel(), body.nemesisBrain().keys(), body.nemesisBrain().hunter().navigator().failures() > 0
                        ? " no way " + body.nemesisBrain().hunter().navigator().failures() : "");
    }

    private static void equals(GameTestHelper helper, int each, String name, ItemStack... gear) {
        Rounds rounds = new Rounds(Arena.enter(helper), 14, 1800) {
            private final List<NemesisPlayer> all = new ArrayList<>();
            private int decided;
            private int ticks;

            @Override
            void begin(int round) {
                this.all.clear();
                NemesisConfig.MIN_RETURN.set(60_000);
                this.arena.player(2, 2, GameType.CREATIVE);
                for (int i = 0; i < each * 2; i++) {
                    this.all.add(this.arena.nemesis(i % 2 == 0 ? 5 : 19, 12 + (i / 2) * 3 - (each - 1) * 1.5, gear));
                }
                Squads squads = SquadTests.squads(this.arena);
                squads.split(2);
                squads.command(Group.ALL, Order.of(Duty.BATTLE));
            }

            @Override
            String look() {
                if (this.clock % 40 == 0) {
                    this.trace.add(this.clock / 20 + " s: " + this.all.stream().map(body -> keys(this.arena, body)).toList());
                }
                long left = this.all.stream().filter(body -> body.isAlive() && body.rival().squad() == this.all.get(0).rival().squad()).count();
                long right = this.all.stream().filter(body -> body.isAlive() && body.rival().squad() != this.all.get(0).rival().squad()).count();
                if (left > 0 && right > 0) {
                    return null;
                }
                this.decided++;
                this.ticks += this.clock;
                return left + " : " + right;
            }

            @Override
            void summary() {
                log("%s, %d against %d: %d of 14 fights decided, on average after %.1f s", name, each, each, this.decided, this.ticks / 20.0 / Math.max(1, this.decided));
            }
        };
        helper.onEachTick(() -> rounds.tick(helper));
    }

    @GameTest(template = Arena.TEMPLATE, batch = "measure_1", timeoutTicks = LONG)
    public static void ironAgainstIron(GameTestHelper helper) {
        equals(helper, 1, "Iron", Duels.IRON);
    }

    @GameTest(template = Arena.TEMPLATE, batch = "measure_2", timeoutTicks = LONG)
    public static void swordsOnly(GameTestHelper helper) {
        equals(helper, 1, "Swords only", new ItemStack(Items.IRON_SWORD));
    }

    @GameTest(template = Arena.TEMPLATE, batch = "measure_3", timeoutTicks = LONG)
    public static void threeAgainstThree(GameTestHelper helper) {
        equals(helper, 3, "Iron", Duels.IRON);
    }

    @GameTest(template = Arena.TEMPLATE, batch = "measure_4", timeoutTicks = LONG)
    public static void netherite(GameTestHelper helper) {
        equals(helper, 1, "Netherite", new ItemStack(Items.NETHERITE_SWORD), new ItemStack(Items.NETHERITE_AXE), new ItemStack(Items.SHIELD), new ItemStack(Items.NETHERITE_HELMET),
                new ItemStack(Items.NETHERITE_CHESTPLATE), new ItemStack(Items.NETHERITE_LEGGINGS), new ItemStack(Items.NETHERITE_BOOTS), new ItemStack(Items.GOLDEN_APPLE, 6),
                new ItemStack(Items.COOKED_BEEF, 16));
    }

    @GameTest(template = Arena.TEMPLATE, batch = "measure_5", timeoutTicks = LONG)
    public static void aroundTheWall(GameTestHelper helper) {
        Rounds rounds = new Rounds(Arena.enter(helper), 30, 400) {
            private NemesisPlayer nemesis;
            private ServerPlayer player;
            private int slowest;

            @Override
            void begin(int round) {
                this.arena.wall(11, 1, 11, 19);
                this.nemesis = this.arena.nemesis(4, 4, new ItemStack(Items.IRON_SWORD));
                this.player = this.arena.player(18, 4, GameType.SURVIVAL);
            }

            @Override
            String look() {
                if (this.clock % 10 == 0) {
                    this.trace.add(this.clock + ": " + keys(this.arena, this.nemesis));
                }
                if (this.player.getHealth() == this.player.getMaxHealth()) {
                    return null;
                }
                this.slowest = Math.max(this.slowest, this.clock);
                return "hit";
            }

            @Override
            void summary() {
                log("Around the wall: slowest %d ticks", this.slowest);
            }
        };
        helper.onEachTick(() -> rounds.tick(helper));
    }

    @GameTest(template = Arena.TEMPLATE, batch = "measure_7", timeoutTicks = LONG)
    public static void fleeing(GameTestHelper helper) {
        Rounds rounds = new Rounds(Arena.enter(helper), 12, 600) {
            private NemesisPlayer nemesis;
            private final List<Mob> mobs = new ArrayList<>();
            private int sum;

            @Override
            void begin(int round) {
                this.mobs.forEach(Entity::discard);
                this.mobs.clear();
                NemesisConfig.MIN_RETURN.set(60_000);
                this.arena.player(12, 12, GameType.SPECTATOR);
                if (round == 0) {
                    this.arena.loadAround(this.arena.outside(0, 0), 10);
                }
                this.nemesis = this.arena.nemesis(this.arena.outside(0, 0), new ItemStack(Items.IRON_SWORD), new ItemStack(Items.COOKED_BEEF, 16));
                SquadTests.squads(this.arena).command(Group.ALL, Order.of(Duty.SURVIVE));
            }

            @Override
            String look() {
                if (this.clock == 65) {
                    for (int i = 0; i < 9; i++) {
                        Mob mob = this.arena.spawn(EntityType.VINDICATOR, 12, 12);
                        Vec3 place = this.arena.outside(-20, i * 2 - 8);
                        mob.moveTo(place.x, place.y, place.z, 0.0F, 0.0F);
                        mob.setTarget(this.nemesis);
                        this.mobs.add(mob);
                    }
                }
                if (this.clock % 20 == 0 && this.clock > 60) {
                    this.trace.add(this.clock / 20 + " s: " + keys(this.arena, this.nemesis) + " closest " + Math.round(this.mobs.stream().mapToDouble(mob -> mob.distanceTo(this.nemesis))
                            .min().orElse(0.0)));
                }
                this.sum += this.clock > 65 && this.nemesis.isAlive() ? 1 : 0;
                if (this.nemesis.isAlive()) {
                    return null;
                }
                this.trace.forEach(line -> log("    %s", line));
                return "dead";
            }

            @Override
            void summary() {
                log("Fleeing from nine vindicators: alive for %.1f of 26.7 s on average", this.sum / 12.0 / 20.0);
                this.mobs.forEach(Entity::discard);
            }
        };
        helper.onEachTick(() -> rounds.tick(helper));
    }

    /** The hardest opponent of the learning tests, with everything that happens in the first fights after practicing. */
    @GameTest(template = Arena.TEMPLATE, batch = "measure_0", timeoutTicks = 250_000)
    public static void ravager(GameTestHelper helper) {
        ProofTests.prove(helper, EntityType.RAVAGER);
    }

    /** What the server has to do for many of them at once. */
    @GameTest(template = Arena.TEMPLATE, batch = "measure_6", timeoutTicks = LONG)
    public static void sixteenAtOnce(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.player(2, 2, GameType.CREATIVE);
        NemesisConfig.MIN_RETURN.set(5);
        for (int i = 0; i < 16; i++) {
            arena.nemesis(arena.outside(i % 2 * 24 - 12, i * 2 - 16), Duels.IRON);
        }
        Squads squads = SquadTests.squads(arena);
        squads.split(2);
        squads.command(Group.ALL, Order.of(Duty.BATTLE));
        int[] ticks = {0};
        double[] sum = {0.0};
        double[] worst = {0.0};
        helper.onEachTick(() -> {
            if (ticks[0]++ > 40) {
                // The server measures its own ticks
                double last = arena.server().tickTimes[(arena.server().getTickCount() - 1) % 100] / 1.0E6;
                sum[0] += last;
                worst[0] = Math.max(worst[0], last);
            }
            if (ticks[0] == 1241) {
                log("Sixteen of them fight in two teams: %.1f ms per tick on average, at most %.1f ms, %d alive", sum[0] / 1200.0, worst[0],
                        Rivals.get(arena.server()).bodies().stream().filter(NemesisPlayer::isAlive).count());
                helper.succeed();
            }
        });
    }
}

package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Order;
import com.projectnemesis.squad.Squad;
import com.projectnemesis.squad.Squads;
import com.projectnemesis.squad.Treasure;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Everything that can keep a whole team busy for nothing: treasures high up or deep down, water that pushes them back, and
 * crowds. Every scene is played several times: {@code ./gradlew runGameTestServer -Psuite=stuck}
 */
@GameTestHolder(StuckTests.NAMESPACE)
public final class StuckTests {
    static final String NAMESPACE = ProjectNemesis.MOD_ID + "_stuck";
    private static final int ROUNDS = 4;
    private static final int LIMIT = 20 * 120;
    /** So long the water has to get everywhere. */
    private static final int WATER_RUNS = 100;
    private static final ItemStack[] BARE = with(Duels.IRON, new ItemStack(Items.COOKED_BEEF, 16));
    /** What everybody has with him as long as nobody has chosen a kit. */
    private static final ItemStack[] TOOLS = with(BARE, new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.IRON_SHOVEL), new ItemStack(Items.COBBLESTONE, 64));

    private StuckTests() {
    }

    private static ItemStack[] with(ItemStack[] gear, ItemStack... more) {
        return Stream.concat(Stream.of(gear), Stream.of(more)).toArray(ItemStack[]::new);
    }

    /** Where they begin, where they bring it, and where it is. */
    private record Plan(BlockPos start, BlockPos base, BlockPos treasure) {
        private static Plan of(int startX, int startY, int x, int y) {
            return new Plan(new BlockPos(startX, startY, 0), new BlockPos(startX, startY, 0), new BlockPos(x, y, 0));
        }
    }

    private enum Scene {
        /** One block wide and ten blocks high. */
        TOWER {
            @Override
            Plan build(Site site) {
                site.fill(Blocks.STONE, 10, 0, 0, 10, 9, 0);
                return Plan.of(-12, 0, 10, 10);
            }
        },
        /** It floats in the air. */
        ISLAND {
            @Override
            Plan build(Site site) {
                site.fill(Blocks.STONE, 8, 11, -2, 12, 11, 2);
                return Plan.of(-12, 0, 10, 12);
            }
        },
        /** They are on a hill, and it lies at the bottom of a narrow shaft. */
        SHAFT {
            @Override
            Plan build(Site site) {
                site.fill(Blocks.STONE, -20, 0, -10, 20, 9, 10);
                site.fill(Blocks.AIR, 10, 0, 0, 11, 9, 1);
                return Plan.of(-12, 10, 10, 0);
            }
        },
        /** A stream comes down the stairs they have to go up. */
        STREAM {
            @Override
            Plan build(Site site) {
                for (int i = 0; i < 12; i++) {
                    site.fill(Blocks.STONE, i - 4, 0, -3, i - 4, i, 3);
                    site.fill(Blocks.STONE, i - 4, 0, -4, i - 4, i + 3, -4);
                    site.fill(Blocks.STONE, i - 4, 0, 4, i - 4, i + 3, 4);
                }
                site.fill(Blocks.STONE, 8, 0, -4, 16, 11, 4);
                site.fill(Blocks.WATER, 8, 12, -3, 8, 12, 3);
                return Plan.of(-12, 0, 13, 12);
            }
        },
        /** They begin in a hole into which water falls. */
        HOLE {
            @Override
            Plan build(Site site) {
                site.fill(Blocks.STONE, -20, 0, -8, 20, 4, 8);
                site.fill(Blocks.AIR, -14, 0, -1, -12, 4, 1);
                site.fill(Blocks.WATER, -11, 5, 0, -11, 5, 0);
                return new Plan(new BlockPos(-13, 0, 0), new BlockPos(-4, 5, 5), new BlockPos(10, 5, 0));
            }
        },
        /** They begin at the end of a ditch, and the water pushes them against the wall. */
        DITCH {
            @Override
            Plan build(Site site) {
                site.fill(Blocks.STONE, -20, 0, -8, 20, 4, 8);
                site.fill(Blocks.AIR, -14, 1, 0, -8, 4, 0);
                site.fill(Blocks.AIR, -7, 2, 0, 0, 4, 0);
                site.fill(Blocks.WATER, 0, 2, 0, 0, 2, 0);
                return new Plan(new BlockPos(-14, 1, 0), new BlockPos(-4, 5, 5), new BlockPos(10, 5, 0));
            }
        },
        /** In the middle of a pen full of cows, and the door is narrow. */
        COWS {
            @Override
            Plan build(Site site) {
                site.fill(Blocks.STONE, 6, 0, -4, 14, 3, 4);
                site.fill(Blocks.AIR, 7, 0, -3, 13, 3, 3);
                site.fill(Blocks.AIR, 6, 0, 0, 6, 1, 0);
                for (int i = 0; i < 16; i++) {
                    Cow cow = EntityType.COW.create(site.arena.level);
                    Vec3 place = Vec3.atBottomCenterOf(site.at(7 + i % 7, 0, i / 7 * 2 - 2));
                    cow.moveTo(place.x, place.y, place.z, 0.0F, 0.0F);
                    site.arena.level.addFreshEntity(cow);
                }
                return Plan.of(-12, 0, 10, 0);
            }
        },
        /** On a pole in a room with a narrow door. */
        ROOM {
            @Override
            Plan build(Site site) {
                site.fill(Blocks.STONE_BRICKS, 6, 0, -4, 14, 9, 4);
                site.fill(Blocks.AIR, 7, 0, -3, 13, 8, 3);
                site.fill(Blocks.AIR, 6, 0, 0, 6, 1, 0);
                site.fill(Blocks.STONE_BRICKS, 10, 0, 0, 10, 4, 0);
                return Plan.of(-12, 0, 10, 5);
            }
        },
        /** At the bottom of a pool. */
        POOL {
            @Override
            Plan build(Site site) {
                site.fill(Blocks.STONE, -20, 0, -8, 20, 4, 8);
                site.fill(Blocks.WATER, 7, 0, -3, 13, 4, 3);
                return Plan.of(-12, 5, 10, 0);
            }
        },
        /** On a tower that stands in deep water. */
        LIGHTHOUSE {
            @Override
            Plan build(Site site) {
                site.fill(Blocks.STONE, -20, 0, -8, 20, 4, 8);
                site.fill(Blocks.WATER, 4, 0, -6, 16, 4, 6);
                site.fill(Blocks.STONE, 10, 0, 0, 10, 11, 0);
                return Plan.of(-12, 5, 10, 12);
            }
        },
        /** On a cliff with a waterfall. */
        WATERFALL {
            @Override
            Plan build(Site site) {
                site.fill(Blocks.STONE, 8, 0, -8, 18, 9, 8);
                site.fill(Blocks.WATER, 9, 10, -2, 9, 10, 2);
                return Plan.of(-12, 0, 13, 10);
            }
        };

        abstract Plan build(Site site);
    }

    /** Open land to build something on. All positions are seen from its middle, 0 is the height at which one stands. */
    private static final class Site {
        private static final int WIDE = 26;
        private static final int HIGH = 24;
        private static final int GROUND = -60;

        private final Arena arena;
        private final BlockPos middle;

        private Site(Arena arena) {
            this.arena = arena;
            this.middle = BlockPos.containing(arena.outside(0, 0)).atY(GROUND);
        }

        private BlockPos at(int x, int y, int z) {
            return this.middle.offset(x, y, z);
        }

        private void fill(Block block, int fromX, int fromY, int fromZ, int toX, int toY, int toZ) {
            for (BlockPos pos : BlockPos.betweenClosed(this.at(fromX, fromY, fromZ), this.at(toX, toY, toZ))) {
                this.arena.level.setBlock(pos, block.defaultBlockState(), 2 | 16);
            }
        }

        private void clear() {
            for (BlockPos pos : BlockPos.betweenClosed(this.at(-WIDE, -3, -WIDE), this.at(WIDE, HIGH, WIDE))) {
                int y = pos.getY() - this.middle.getY();
                BlockState state = (y >= 0 ? Blocks.AIR : y == -1 ? Blocks.GRASS_BLOCK : Blocks.DIRT).defaultBlockState();
                if (this.arena.level.getBlockState(pos) != state) {
                    this.arena.level.setBlock(pos, state, 2 | 16);
                }
            }
            AABB box = new AABB(this.at(-WIDE, -3, -WIDE), this.at(WIDE, HIGH, WIDE));
            this.arena.level.getEntitiesOfClass(Entity.class, box, entity -> !(entity instanceof Player)).forEach(Entity::discard);
        }
    }

    @GameTestGenerator
    public static Collection<TestFunction> all() {
        List<TestFunction> tests = new ArrayList<>();
        for (Scene scene : Scene.values()) {
            tests.add(test(scene, 1, "tools", TOOLS));
            tests.add(test(scene, 4, "tools", TOOLS));
        }
        for (Scene scene : new Scene[]{Scene.TOWER, Scene.ISLAND, Scene.SHAFT}) {
            tests.add(test(scene, 3, "nothing", BARE));
        }
        return tests;
    }

    private static TestFunction test(Scene scene, int many, String what, ItemStack[] gear) {
        String name = scene.name().toLowerCase(Locale.ROOT) + "_" + many + "_with_" + what;
        return new TestFunction("stuck_" + name, "stucktests." + name, NAMESPACE + ":" + Arena.TEMPLATE, ROUNDS * (LIMIT + WATER_RUNS + 20), 0L, true,
                helper -> {
                    Play play = new Play(helper, scene, many, gear, name);
                    helper.onEachTick(play::tick);
                });
    }

    private static final class Play {
        private final GameTestHelper helper;
        private final Scene scene;
        private final int many;
        private final ItemStack[] gear;
        private final String name;
        private int round = -1;
        private int clock;
        private int taken;
        private Squads squads;
        private Squad team;
        private Treasure treasure;
        private Stalls stalls;
        private int home;
        private int ticks;
        private int stalled;

        private Play(GameTestHelper helper, Scene scene, int many, ItemStack[] gear, String name) {
            this.helper = helper;
            this.scene = scene;
            this.many = many;
            this.gear = gear;
            this.name = name;
        }

        private void tick() {
            if (this.round < 0) {
                this.next();
                return;
            }
            if (this.clock++ == WATER_RUNS) {
                this.squads.wake(Group.ALL, true);
            }
            if (this.clock <= WATER_RUNS) {
                return;
            }
            this.stalls.look(this.squads.rivals().bodies());
            if (this.taken < 0 && this.treasure.state() == Treasure.State.CARRIED) {
                this.taken = this.clock - WATER_RUNS;
            }
            boolean done = this.treasure.state() == Treasure.State.HOME && this.treasure.squad() == this.team.id();
            if (!done && this.clock < LIMIT + WATER_RUNS) {
                return;
            }
            int time = this.clock - WATER_RUNS;
            this.home += done ? 1 : 0;
            this.ticks += time;
            this.stalled += this.stalls.seconds();
            ProjectNemesis.LOGGER.info(String.format(Locale.ROOT, "[Stuck] %s, round %d: %s, %s after %.0f s, stalled %d s, %s", this.name, this.round,
                    this.taken < 0 ? "never taken" : "taken after " + this.taken / 20 + " s", done ? "home" : "NOT HOME", time / 20.0, this.stalls.seconds(),
                    this.squads.rivals().bodies().stream().map(SquadTests::state).toList()));
            this.next();
        }

        private void next() {
            if (++this.round == ROUNDS) {
                ProjectNemesis.LOGGER.info(String.format(Locale.ROOT, "[Stuck] = %s: %d of %d at home, %.0f s on average, stalled %d s", this.name, this.home, ROUNDS,
                        this.ticks / 20.0 / ROUNDS, this.stalled));
                this.helper.succeed();
                return;
            }
            this.clock = 0;
            this.taken = -1;
            Arena arena = Arena.enter(this.helper);
            arena.player(2, 2, GameType.CREATIVE);
            arena.loadAround(arena.outside(0, 0), 4);
            Site site = new Site(arena);
            site.clear();
            Plan plan = this.scene.build(site);
            this.squads = SquadTests.squads(arena);
            this.team = this.squads.create();
            this.squads.base(this.team, GlobalPos.of(arena.level.dimension(), site.at(0, 0, 0).offset(plan.base)));
            BlockPos place = site.at(0, 0, 0).offset(plan.treasure);
            arena.level.setBlockAndUpdate(place, Blocks.GOLD_BLOCK.defaultBlockState());
            this.treasure = this.squads.treasures().mark(arena.level, place, null, null);
            for (int i = 0; i < this.many; i++) {
                Vec3 start = Vec3.atBottomCenterOf(site.at(0, 0, 0).offset(plan.start));
                this.squads.join(arena.nemesis(plan.start.equals(plan.base) ? start.add(0.0, 0.0, i * 1.5 - 2.0) : start, this.gear).rival(), this.team);
            }
            this.squads.command(Group.ALL, Order.of(Duty.STEAL));
            this.squads.wake(Group.ALL, false);
            this.stalls = new Stalls(this.name);
        }
    }
}

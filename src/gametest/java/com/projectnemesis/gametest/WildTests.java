package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.plan.Personality;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.rival.Rivals;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Hunts through a normal world with hills, forests, water and caves, at normal speed, because land has to be generated on
 * the way. Runs with {@code ./gradlew runGameTestServer -Pwild}.
 */
@GameTestHolder(WildTests.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class WildTests {
    static final String NAMESPACE = ProjectNemesis.MOD_ID + "_wild";
    private static final int PATIENCE = 20 * 240;

    private enum Hideout { SURFACE, CAVE, TOWER }

    private record Trip(int x, int z, Hideout hideout, int distance) {
    }

    private WildTests() {
    }

    @GameTest(template = Arena.TEMPLATE, batch = "wild", timeoutTicks = 100_000)
    public static void findsPlayersInANormalWorld(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.server().getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(true, arena.server());
        NemesisConfig.DEBUG.set(true);
        Random random = new Random(Integer.getInteger("projectnemesis.places", 12));
        List<Trip> trips = new ArrayList<>();
        for (int i = 0; i < 14; i++) {
            Hideout hideout = i % 5 == 3 ? Hideout.CAVE : i % 5 == 4 ? Hideout.TOWER : Hideout.SURFACE;
            trips.add(new Trip(random.nextInt(12_000) - 6000, random.nextInt(12_000) - 6000, hideout, 120 + random.nextInt(60)));
        }
        Hunt hunt = new Hunt(arena, trips);
        long[] last = {System.currentTimeMillis()};
        helper.onEachTick(() -> {
            long rest = 50L - (System.currentTimeMillis() - last[0]);
            if (rest > 0) {
                try {
                    Thread.sleep(rest);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            last[0] = System.currentTimeMillis();
            if (hunt.tick()) {
                ProjectNemesis.LOGGER.info("[Measured] Found {} of {} players, died {} times on the way", hunt.found, trips.size(), hunt.deaths);
                arena.check(hunt.found >= trips.size() * 0.75, "He found only " + hunt.found + " of " + trips.size() + " players");
                helper.succeed();
            }
        });
    }

    private static final class Hunt {
        private final Arena arena;
        private final ServerLevel level;
        private final List<Trip> trips;
        private int next;
        private Trip trip;
        private ServerPlayer player;
        private NemesisPlayer nemesis;
        private int clock;
        private int found;
        private int deaths;
        private double distance;
        private Vec3 spot;
        private double closest;

        private Hunt(Arena arena, List<Trip> trips) {
            this.arena = arena;
            this.level = arena.level;
            this.trips = trips;
        }

        /** @return true when all trips are over */
        private boolean tick() {
            if (this.trip == null) {
                if (this.next == this.trips.size()) {
                    return true;
                }
                this.begin(this.trips.get(this.next++));
                return false;
            }
            this.clock++;
            if (this.player.position().distanceTo(this.spot) > 0.5) {
                // Nobody moves him, but a hit would push him away
                this.arena.move(this.player, this.spot);
            }
            if (this.nemesis.isAlive()) {
                this.closest = Math.min(this.closest, this.nemesis.distanceTo(this.player));
            }
            boolean hit = this.player.getLastHurtByMob() == this.nemesis && this.nemesis != null;
            boolean dead = this.nemesis.isDeadOrDying();
            if (hit || dead || this.clock > PATIENCE) {
                this.found += hit ? 1 : 0;
                this.deaths += dead ? 1 : 0;
                ProjectNemesis.LOGGER.info(String.format(Locale.ROOT, "[Measured] %s at %s, %.0f blocks away: %s after %.0f s, %.1f blocks per second, %d ticks without a way, closest %.1f, %s, health %.0f, now at %s",
                        this.trip.hideout, this.player.blockPosition().toShortString(), this.distance, hit ? "found" : dead ? "DIED" : "NOT FOUND", this.clock / 20.0,
                        this.distance / this.clock * 20.0, this.nemesis.nemesisBrain().hunter().navigator().waited(), this.closest, this.nemesis.nemesisBrain().hunter().activity(), this.nemesis.getHealth(), this.nemesis.blockPosition().toShortString()));
                this.arena.server().getPlayerList().remove(this.player);
                List.copyOf(Rivals.get(this.arena.server()).all()).forEach(Rivals.get(this.arena.server())::forget);
                this.trip = null;
            }
            return false;
        }

        private void begin(Trip trip) {
            this.trip = trip;
            this.clock = 0;
            this.closest = 1.0E9;
            BlockPos place = this.land(trip.x, trip.z);
            if (trip.hideout == Hideout.CAVE) {
                place = place.below(22);
                BlockPos.betweenClosed(place.offset(-2, -1, -2), place.offset(2, 3, 2)).forEach(pos -> this.level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState()));
                BlockPos.betweenClosed(place.offset(-1, 0, -1), place.offset(1, 2, 1)).forEach(pos -> this.level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
            } else if (trip.hideout == Hideout.TOWER) {
                for (int i = 0; i < 14; i++) {
                    this.level.setBlockAndUpdate(place, Blocks.OAK_LOG.defaultBlockState());
                    place = place.above();
                }
            }
            this.player = this.arena.player(0, 0, GameType.SURVIVAL);
            Arena.toughen(this.player);
            this.spot = Vec3.atBottomCenterOf(place);
            this.arena.move(this.player, this.spot);
            double angle = trip.x * 0.37;
            BlockPos start = this.land(trip.x + (int) (Math.cos(angle) * trip.distance), trip.z + (int) (Math.sin(angle) * trip.distance));
            this.nemesis = Rivals.get(this.arena.server()).summon(this.level, Vec3.atBottomCenterOf(start), this.player);
            this.nemesis.rival().setPersonality(Personality.BERSERKER);
            this.distance = this.nemesis.distanceTo(this.player);
            NemesisConfig.LEARNING.set(false);
        }

        /** The next place near these coordinates that is not in the sea. */
        private BlockPos land(int x, int z) {
            BlockPos pos = BlockPos.ZERO;
            for (int i = 0; i < 60; i++) {
                int px = x + (int) (Math.cos(i * 2.4) * i * 3.0);
                int pz = z + (int) (Math.sin(i * 2.4) * i * 3.0);
                this.level.getChunk(px >> 4, pz >> 4);
                pos = this.level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, new BlockPos(px, 0, pz));
                if (this.level.getBlockState(pos.below()).getFluidState().isEmpty()) {
                    return pos;
                }
            }
            return pos;
        }
    }
}

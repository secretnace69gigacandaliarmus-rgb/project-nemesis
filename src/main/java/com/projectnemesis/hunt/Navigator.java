package com.projectnemesis.hunt;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.Hands;
import com.projectnemesis.body.Legs;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.rival.Rivals;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Brings him to a place. It searches the way piece by piece while he is already walking, and presses the keys that lead
 * along it: sprinting, jumping, digging, building bridges, opening doors.
 */
public final class Navigator {
    private static final int FIRST_LIMIT = 700;
    /** For every level of {@link Patience}. */
    private static final int[] LIMITS = {2600, 9000, 9000, 24_000};
    private static final int STUCK_TICKS = 50;
    /** Digging takes its time. But a block is placed within a moment, or something is in the way. */
    private static final int DIG_TICKS = 600;
    private static final int BUILD_TICKS = 70;
    /** Several in the same column only get up if all of them jump at the same moment. A jump onto a new block takes nine ticks. */
    private static final int HOP_TICKS = 10;
    /** So long he keeps building where somebody else builds as well, after he has looked for another place once. */
    private static final int SHARE_TICKS = 20 * 10;
    /** He looks at where others build towers up to this far away. */
    private static final double NEIGHBORS = 24.0;
    /** The same if he makes new plans all the time, for example because the one he hunts never stands still. */
    private static final int LINGER_TICKS = 70;
    private static final int AVOID_TICKS = 20 * 40;
    private static final int SHORT_OF_AIR = 120;
    private static final int ENOUGH_AIR = 295;
    /** Before it gets that far he comes up while swimming. */
    private static final int OUT_OF_BREATH = 150;
    /** After he lets go of the keys he slides on, all in all so many times as far as he still moves. */
    private static final double SLIDE = 2.2;
    private static final Direction[] UP_FIRST = {Direction.UP, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.DOWN};

    private final NemesisPlayer player;
    private final Legs legs;
    private final Hands hands;

    @Nullable
    private Path path;
    private int index;
    @Nullable
    private PathFinder search;
    private int searchJoins;
    @Nullable
    private BlockPos searchGoal;
    private int plannedAt = -100;
    private int sinceProgress;
    /** So many ticks the current step may take. */
    private int allowed = STUCK_TICKS;
    /** The column in which he builds a tower right now. */
    @Nullable
    private BlockPos tower;
    private int sharesUntil;
    /** Ticks he has spent more or less here, no matter how often he has changed his plans. */
    private Vec3 anchor = Vec3.ZERO;
    private int lingers;
    /** Until then he takes a step back, so that somebody else gets through the door. */
    private int politeUntil;
    private int failures;
    /** How often he had to stop because he does not want to break something. */
    private int refusals;
    /** Places where he got stuck, how often, and those he avoids for a while because of that. */
    private final Map<BlockPos, Integer> stuckAt = new HashMap<>();
    private final Map<BlockPos, Integer> avoided = new HashMap<>();
    private final Patience patience = new Patience();
    private final Quarry quarry;
    private int doorPause;
    private boolean careful;
    /** He is locked in and digs himself out, even if he does not break anything otherwise. */
    private int freeing;
    private int locked;
    private int lockChecked;
    private boolean working;
    private boolean gasping;
    private int waited;
    /** When somebody has last asked him to go somewhere. */
    private int askedAt = -100;
    @Nullable
    private BlockPos wanted;
    /** The way to the surface while he is short of air. */
    @Nullable
    private List<BlockPos> toAir;
    private int rescue;

    public Navigator(NemesisPlayer player) {
        this.player = player;
        this.legs = player.legs();
        this.hands = player.hands();
        this.quarry = new Quarry(player);
    }

    /** A new goal has nothing to do with what went wrong before. */
    public void startOver() {
        this.stop();
        this.plannedAt = -100;
        this.failures = 0;
        this.refusals = 0;
        this.patience.forget();
        this.quarry.close();
    }

    /** Forgets the current way, for example because a fight begins. */
    public void stop() {
        this.path = null;
        this.search = null;
        this.sinceProgress = 0;
        this.working = false;
        this.tower = null;
        this.hands.stopDigging();
    }

    /** Stays where he is. In water he keeps his head above it, and if somebody builds a tower right here he jumps with him. */
    public void rest() {
        boolean hops = this.player.onGround() && this.hopsNow() && this.neighbors().anyMatch(other -> other.buildsIn(Hunter.cell(this.player)));
        this.legs.press(0, 0, hops || this.player.isInWater(), false, false);
    }

    /** How often in a row he found no way or got stuck. */
    public int failures() {
        return this.failures;
    }

    /** Digging or building right now, so an interruption would waste time. */
    public boolean isWorking() {
        return this.working;
    }

    /**
     * Moves one tick towards a goal that may move itself.
     *
     * @param sneak walk quietly
     * @return false if he has no way at the moment
     */
    public boolean goTo(BlockPos goal, double radius, boolean hurry, boolean sneak) {
        return this.go(goal, radius, hurry, sneak, false);
    }

    /** The same for somebody who has no reason to break anything. He uses doors, and only builds if there is no other way. */
    public boolean walkTo(BlockPos goal, double radius, boolean hurry) {
        return this.go(goal, radius, hurry, false, true);
    }

    /** The places on the way he is going to walk, the next one first. Empty if he has no way at the moment. */
    public List<BlockPos> ahead() {
        List<BlockPos> places = new ArrayList<>();
        for (int i = this.index; this.path != null && i < this.path.size(); i++) {
            places.add(this.path.get(i).pos());
        }
        return places;
    }

    /** Where he wants to get at the moment, null if he stays where he is. */
    @Nullable
    public BlockPos goal() {
        return this.isAsked() ? this.wanted : null;
    }

    /** Where he is on his way at the moment, for the log and the tests. */
    public String story() {
        String step = this.path == null ? this.search == null ? "no way" : "looking for a way"
                : String.format(Locale.ROOT, "%s, step %d of %d%s", this.path.get(Math.min(this.index, this.path.size() - 1)), this.index + 1, this.path.size(), this.path.complete() ? "" : " of a part");
        return step + ", for " + this.sinceProgress + " ticks" + (this.working ? ", working" : "") + ", " + this.failures + " failures, patience " + this.patience.level();
    }

    /** Whether he wanted to get somewhere just now, no matter whether he knows a way. */
    public boolean isAsked() {
        return this.player.tickCount - this.askedAt <= 1;
    }

    /** From now on he breaks things for a while if he has to, also if he would not do it otherwise. */
    public void digOut() {
        this.freeing = 300;
    }

    private boolean go(BlockPos goal, double radius, boolean hurry, boolean sneak, boolean wantsCare) {
        if (this.player.tickCount - this.askedAt > 5) {
            this.lingers = 0;
        }
        this.askedAt = this.player.tickCount;
        this.wanted = goal;
        this.freeing = Math.max(0, this.freeing - 1);
        if (wantsCare && this.freeing == 0 && this.path == null && this.player.tickCount - this.lockChecked >= 40) {
            this.lockChecked = this.player.tickCount;
            this.locked = this.lockedIn() ? this.locked + 1 : 0;
            if (this.locked >= 3) {
                this.locked = 0;
                this.freeing = 300;
            }
        }
        boolean careful = wantsCare && this.freeing == 0;
        if (careful != this.careful) {
            this.careful = careful;
            this.startOver();
        }
        if (this.catchBreath()) {
            return true;
        }
        if (this.cutFree()) {
            this.plannedAt = Math.min(this.plannedAt, this.player.tickCount - 8);
            this.sinceProgress = 0;
            return true;
        }
        if (this.quarry.isBusy()) {
            // The way needs more blocks than he has, so he digs some of them up first
            this.path = null;
            this.search = null;
            this.sinceProgress = 0;
            this.plannedAt = -100;
            this.working = this.quarry.dig();
            if (this.working) {
                return true;
            }
        }
        if (this.quarry.isOpen()) {
            this.plan(this.quarry.spot(), 0.0);
        } else {
            this.patience.watch(Hunter.cell(this.player), goal, 1);
            this.plan(goal, radius);
        }
        if (this.doorPause > 0) {
            this.doorPause--;
        }
        if (this.path == null) {
            this.waited++;
            this.rest();
            return false;
        }
        this.follow(hurry, sneak);
        return this.path != null;
    }

    /** In a hole that is not larger than himself, for example the one in which he has hidden. */
    private boolean lockedIn() {
        BlockPos feet = Hunter.cell(this.player);
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos next = feet.relative(side);
            // blocks() is false for doors as well
            boolean low = !this.blocks(next.below()) && !this.blocks(next);
            boolean level = !this.blocks(next) && !this.blocks(next.above());
            boolean high = !this.blocks(next.above()) && !this.blocks(next.above(2)) && !this.blocks(feet.above(2));
            if (low || level || high) {
                return false;
            }
        }
        return this.player.onGround();
    }

    /** Ticks he has spent without a way, for tests. */
    public int waited() {
        return this.waited;
    }

    // ------------------------------------------------------------------ Breathing

    /** When his air runs out he forgets everything else and swims to the nearest place where he can breathe. */
    private boolean catchBreath() {
        boolean under = this.player.isUnderWater();
        int air = this.player.getAirSupply();
        if (this.toAir == null) {
            if (!under || air > SHORT_OF_AIR || this.player.hasEffect(MobEffects.WATER_BREATHING) || this.nearlyThere(air)) {
                return false;
            }
            this.stop();
            this.toAir = this.searchAir();
            this.rescue = 0;
            if (NemesisConfig.DEBUG.get()) {
                ProjectNemesis.LOGGER.info("{} at {}: short of air, {} steps to the surface", this.player.getGameProfile().getName(), this.player.position(), this.toAir.size());
            }
        } else if (!under && air > ENOUGH_AIR || !this.player.isInWater() && !under) {
            this.toAir = null;
            this.plannedAt = -100;
            return false;
        } else if (under && this.player.tickCount % 30 == 0) {
            this.toAir = this.searchAir();
        }
        if (this.rescue % 100 == 99 && NemesisConfig.DEBUG.get()) {
            ProjectNemesis.LOGGER.info("{} at {}: still without air, {} left, {} steps. {}", this.player.getGameProfile().getName(), this.player.position(), air, this.toAir.size(),
                    this.describe(this.toAir.isEmpty() ? Hunter.cell(this.player).above() : this.toAir.get(0)));
        }
        // If the way he has found does not help, straight up is always worth a try
        boolean lost = ++this.rescue > 90 && this.rescue / 60 % 2 == 0;
        if (!under || this.toAir.isEmpty() || lost) {
            this.legs.press(lost ? this.player.getRandom().nextInt(3) - 1 : 0, lost ? this.player.getRandom().nextInt(3) - 1 : 0, true, false, false);
            return true;
        }
        while (this.toAir.size() > 1 && Vec3.atBottomCenterOf(this.toAir.get(0)).distanceToSqr(this.player.position()) < 0.7) {
            this.toAir.remove(0);
        }
        this.swim(this.toAir.get(0), true);
        return true;
    }

    /** Only the last wall is left. Turning back now would mean to start all over again. */
    private boolean nearlyThere(int air) {
        return this.path != null && this.path.complete() && this.path.size() - this.index <= 3 && air > -10 && this.player.getHealth() > 12.0F;
    }

    /** The shortest way through water to a place where his head is in the air. Empty if there is none nearby. */
    private List<BlockPos> searchAir() {
        Terrain terrain = new Terrain(this.player, false);
        Map<BlockPos, BlockPos> from = new HashMap<>();
        ArrayDeque<BlockPos> open = new ArrayDeque<>();
        BlockPos start = Hunter.cell(this.player);
        from.put(start, start);
        open.add(start);
        while (!open.isEmpty() && from.size() < 2500) {
            BlockPos at = open.poll();
            if ((terrain.at(at.getX(), at.getY() + 1, at.getZ()) & Terrain.WATER) == 0) {
                List<BlockPos> way = new ArrayList<>();
                for (BlockPos step = at; !step.equals(start); step = from.get(step)) {
                    way.add(0, step);
                }
                return way;
            }
            for (Direction side : UP_FIRST) {
                BlockPos next = at.relative(side);
                if (!from.containsKey(next) && terrain.free(next.getX(), next.getY(), next.getZ()) && terrain.free(next.getX(), next.getY() + 1, next.getZ())) {
                    from.put(next, at);
                    open.add(next);
                }
            }
        }
        return new ArrayList<>();
    }

    // ------------------------------------------------------------------ Planning

    private void plan(BlockPos goal, double radius) {
        if (this.search != null) {
            if (this.search.search(SearchTime.slice(this.player.server))) {
                this.take(this.search.result());
                this.search = null;
            }
            return;
        }
        int age = this.player.tickCount - this.plannedAt;
        boolean needed;
        if (this.path == null) {
            needed = age > Math.min(60, 4 * this.failures);
        } else {
            double moved = Math.sqrt(this.path.goal().distSqr(goal));
            double away = Math.sqrt(Hunter.cell(this.player).distSqr(goal));
            // When it gets difficult he follows a way to its end, instead of changing his mind halfway
            boolean ending = !this.path.complete() && this.path.size() - this.index < (this.patience.level() == 0 ? 14 : 3);
            needed = age > 10 && (ending || moved > Math.max(1.5, away * 0.15)) && !this.working;
        }
        if (!needed || !this.player.onGround() && !this.player.isInWater() && !this.player.onClimbable()) {
            return;
        }
        Terrain terrain = new Terrain(this.player, this.careful);
        this.avoided.values().removeIf(until -> until < this.player.tickCount);
        this.avoided.keySet().forEach(terrain::forbid);
        this.neighbors().forEach(other -> other.markTowers(terrain));
        // Whoever does not break anything only builds if there is no other way, and only with what he has
        Quarry.Stock stock = this.careful || this.quarry.isOpen() ? Quarry.Stock.of(this.careful && this.failures < 3 ? 0 : this.hands.backpack().blockCount()) : this.quarry.stock();
        BlockPos start = this.standing(terrain);
        this.searchJoins = -1;
        if (this.path != null) {
            // Start a few steps ahead, he will be there when the search is done
            int join = Math.min(this.path.size() - 1, this.index + 3);
            if (join > this.index) {
                this.searchJoins = join;
                start = this.path.get(join).pos();
            }
        }
        this.plannedAt = this.player.tickCount;
        this.searchGoal = goal.immutable();
        int level = this.patience.level();
        int limit = level == 0 && this.path == null ? FIRST_LIMIT : LIMITS[level];
        this.search = new PathFinder(terrain, start, goal, radius, stock, limit, this.player.getAirSupply(), this.patience);
        if (this.path == null && this.search.search(SearchTime.slice(this.player.server) * 3)) {
            this.take(this.search.result());
            this.search = null;
        }
    }

    private BlockPos standing(Terrain terrain) {
        BlockPos feet = Hunter.cell(this.player);
        if (!terrain.free(feet.getX(), feet.getY(), feet.getZ()) && this.player.level().noCollision(this.player, this.player.getBoundingBox().deflate(1.0E-3))) {
            // Something thin shares this block with him, like a glass pane or a fence. He goes around it instead of through it.
            BlockPos beside = this.beside(terrain, feet);
            if (beside != null) {
                return beside;
            }
        }
        if (!terrain.stands(feet.getX(), feet.getY(), feet.getZ()) && this.player.onGround()) {
            BlockPos on = this.player.getOnPos().above();
            if (terrain.stands(on.getX(), on.getY(), on.getZ())) {
                return on;
            }
        }
        return feet;
    }

    /** The next place on his side of whatever he is standing beside. */
    @Nullable
    private BlockPos beside(Terrain terrain, BlockPos feet) {
        BlockPos best = null;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos next = feet.relative(side);
            boolean good = terrain.free(next.getX(), next.getY(), next.getZ()) && terrain.free(next.getX(), next.getY() + 1, next.getZ())
                    && terrain.stands(next.getX(), next.getY(), next.getZ());
            if (good && (best == null || this.flatDistance(Vec3.atBottomCenterOf(next)) < this.flatDistance(Vec3.atBottomCenterOf(best)))) {
                best = next;
            }
        }
        return best;
    }

    private void take(@Nullable Path found) {
        if (this.quarry.isOpen() && (found == null || !found.complete())) {
            // He does not get to the place where he wanted to dig
            this.quarry.giveUp();
            this.plannedAt = -100;
            return;
        }
        if (found != null && found.blocks() > this.hands.backpack().blockCount()) {
            this.quarry.open(found.blocks());
            this.stop();
            this.plannedAt = -100;
            return;
        }
        if (found == null) {
            if (this.path == null || this.path.size() - this.index <= 1) {
                this.failures++;
                this.path = null;
                if (this.failures >= 2) {
                    // There is no other way than the one that did not work before, so he tries that again
                    this.avoided.clear();
                }
                if (this.searchGoal != null) {
                    this.patience.raise(Hunter.cell(this.player), this.searchGoal);
                }
                if (NemesisConfig.DEBUG.get()) {
                    ProjectNemesis.LOGGER.info("{} at {}: no way, {} times in a row", this.player.getGameProfile().getName(), Hunter.cell(this.player).toShortString(), this.failures);
                }
            }
            return;
        }
        BlockPos next = this.path == null || this.index >= this.path.size() ? null : this.path.get(this.index).pos();
        if (this.path != null && this.searchJoins >= this.index && this.searchJoins < this.path.size()
                && this.path.get(this.searchJoins).pos().equals(found.get(0).pos())) {
            // The step before belongs to it as well. It is the place he stands on while he builds.
            int from = Math.max(0, this.index - 1);
            List<Path.Step> joined = new ArrayList<>(this.path.steps().subList(from, this.searchJoins + 1));
            joined.addAll(found.steps().subList(1, found.size()));
            this.path = new Path(joined, found.complete(), found.goal(), found.blocks());
            this.index -= from;
        } else {
            this.path = found;
            this.index = this.nearest(found);
        }
        if (found.complete() && this.refusals == 0) {
            this.failures = 0;
        }
        if (NemesisConfig.DEBUG.get()) {
            ProjectNemesis.LOGGER.info("{} at {}: way to {}, {}, {} steps: {}", this.player.getGameProfile().getName(), Hunter.cell(this.player).toShortString(),
                    found.goal().toShortString(), found.complete() ? "complete" : "part of it", found.size(), found.describe());
        }
        if (!this.path.get(Math.min(this.index, this.path.size() - 1)).pos().equals(next)) {
            // Otherwise a new plan begins with the same step, and that is no progress
            this.sinceProgress = 0;
        }
    }

    /** The blocks around him and where he wants to go, for the log. */
    private String describe(BlockPos next) {
        StringBuilder text = new StringBuilder();
        for (BlockPos column : new BlockPos[]{Hunter.cell(this.player), next}) {
            text.append(column.toShortString()).append(':');
            for (int y = 2; y >= -1; y--) {
                BlockState state = this.player.level().getBlockState(column.above(y));
                text.append(' ').append(state.getBlock().getDescriptionId().replace("block.minecraft.", ""));
                if (!state.getFluidState().isEmpty()) {
                    text.append('~').append(state.getFluidState().getAmount());
                }
            }
            text.append("; ");
        }
        return text.toString();
    }

    /** He may have walked on while the search was running. */
    private int nearest(Path found) {
        int best = 0;
        double bestDistance = Double.MAX_VALUE;
        for (int i = 0; i < Math.min(8, found.size()); i++) {
            double distance = Vec3.atBottomCenterOf(found.get(i).pos()).distanceToSqr(this.player.position());
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ Walking

    private boolean reached(Path way, int number, double tolerance) {
        Path.Step step = way.get(number);
        boolean built = step.kind() == Path.Kind.PILLAR || step.kind() == Path.Kind.BRIDGE || step.kind() == Path.Kind.RAFT;
        if (built && !this.carries(step.pos().below())) {
            // Jumping through this place is not the same as standing there
            return false;
        }
        Vec3 center = Vec3.atBottomCenterOf(step.pos());
        double dx = this.player.getX() - center.x;
        double dz = this.player.getZ() - center.z;
        double dy = this.player.getY() - step.pos().getY();
        // On a slab he is half a block higher than the floor, but that is not the same as the block he wanted to build there
        double above = this.player.isInWater() ? 1.3 : this.getsOff(way, number) ? 0.15 : 0.75;
        return dx * dx + dz * dz < tolerance * tolerance && dy > (built ? -0.2 : -0.6) && dy < above;
    }

    /** From here the way leads away from a ladder. As long as his head is beside the ceiling he bumps into it, and that only makes him climb up again. */
    private boolean getsOff(Path way, int number) {
        if (number + 1 >= way.size()) {
            return false;
        }
        BlockPos here = way.get(number).pos();
        BlockPos next = way.get(number + 1).pos();
        return (here.getX() != next.getX() || here.getZ() != next.getZ()) && next.getY() <= here.getY() && this.player.level().getBlockState(here).is(BlockTags.CLIMBABLE);
    }

    private void linger() {
        Vec3 way = this.player.position().subtract(this.anchor);
        // Jumping at the same place does not count as moving, climbing does
        if (this.working || way.horizontalDistanceSqr() > 0.8 * 0.8 || Math.abs(way.y) > 1.4) {
            this.anchor = this.player.position();
            this.lingers = 0;
        } else {
            this.lingers++;
        }
    }

    private void follow(boolean hurry, boolean sneak) {
        this.linger();
        Path way = this.path;
        // Skip everything he has already reached, also if he took a shortcut
        for (int i = Math.min(way.size() - 1, this.index + 4); i >= this.index; i--) {
            if (this.reached(way, i, i == way.size() - 1 ? 0.35 : 0.55)) {
                this.index = i + 1;
                this.sinceProgress = 0;
                this.working = false;
                break;
            }
        }
        if (this.index >= way.size()) {
            boolean complete = way.complete();
            this.path = null;
            this.refusals = 0;
            if (!complete) {
                // He is as close as this way leads, so he looks for the next one at once
                this.plannedAt = -100;
            }
            this.legs.stand();
            return;
        }
        if (++this.sinceProgress > this.allowed || this.lingers > LINGER_TICKS) {
            this.failures++;
            this.lingers = 0;
            this.remember(way.get(this.index).pos(), this.allowed == BUILD_TICKS);
            if (NemesisConfig.DEBUG.get()) {
                ProjectNemesis.LOGGER.info("{} at {}: stuck on the way to {}. {}", this.player.getGameProfile().getName(), this.player.position(), way.get(this.index),
                        this.describe(way.get(this.index).pos()));
            }
            this.stop();
            // A small jump helps when he hangs at an edge
            this.legs.press(this.player.getRandom().nextBoolean() ? 1 : -1, this.player.getRandom().nextInt(3) - 1, true, false, false);
            return;
        }
        if (this.letsPass()) {
            // Sneaking, because he does not see what is behind him
            this.legs.press(-1, 0, false, false, true);
            return;
        }
        this.carryOut(way.get(this.index), hurry, sneak);
    }

    /**
     * Two of them want to go through the same door, and each of them pushes the other one against the frame. So one of them lets the
     * other one go first.
     */
    private boolean letsPass() {
        int now = this.player.tickCount;
        if (now >= this.politeUntil && !this.working && this.lingers > 12 && this.lingers % 4 == 0 && this.player.horizontalCollision) {
            AABB beside = this.player.getBoundingBox().inflate(0.15, 0.0, 0.15);
            boolean squeezed = this.player.level().getEntitiesOfClass(NemesisPlayer.class, beside, other -> other != this.player && other.isAlive() && other.horizontalCollision
                    && other.getId() < this.player.getId()).stream().anyMatch(other -> !this.player.nemesisBrain().mission().enemy(other));
            if (squeezed) {
                this.politeUntil = now + 12;
            }
        }
        return now < this.politeUntil;
    }

    /**
     * What did not work twice will not work the third time. He looks for another way.
     *
     * @param surely something is in the way, so once is enough
     */
    private void remember(BlockPos pos, boolean surely) {
        if (this.stuckAt.size() > 50) {
            this.stuckAt.clear();
        }
        if (this.stuckAt.merge(pos, 1, Integer::sum) >= 2 || surely) {
            this.stuckAt.remove(pos);
            this.avoided.put(pos, this.player.tickCount + AVOID_TICKS);
        }
    }

    private void carryOut(Path.Step step, boolean hurry, boolean sneak) {
        BlockPos pos = step.pos();
        BlockPos feet = Hunter.cell(this.player);
        BlockPos before = this.index > 0 ? this.path.get(this.index - 1).pos() : feet;
        this.allowed = STUCK_TICKS;
        this.tower = step.kind() == Path.Kind.PILLAR ? this.tower : null;
        if (this.openDoor(pos) || this.makeRoom(step, before)) {
            return;
        }
        this.working = false;
        switch (step.kind()) {
            case BRIDGE -> {
                if (this.floorMissing(pos.below())) {
                    this.bridge(before, pos);
                    return;
                }
            }
            case PILLAR -> {
                this.pillar(before);
                return;
            }
            case RAFT -> {
                if (this.floorMissing(pos.below())) {
                    this.raft(before, pos.below());
                    return;
                }
            }
            case DIG_DOWN -> {
                this.slideTo(this.shaft(pos, before.getY() - 1));
                return;
            }
            case CLIMB -> {
                this.climb(pos);
                return;
            }
            case SWIM -> {
                this.swim(pos, hurry);
                return;
            }
            default -> {
            }
        }
        this.walk(step, pos, before, hurry, sneak);
    }

    private double flatDistance(Vec3 point) {
        double dx = point.x - this.player.getX();
        double dz = point.z - this.player.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    /**
     * The middle of the room that is left in a column between ladders and open trapdoors. Whoever stands only a little too far
     * to one side stands on the upper edge of the ladder and never gets down.
     */
    private Vec3 shaft(BlockPos pos, int top) {
        Level level = this.player.level();
        double west = 0.0;
        double east = 1.0;
        double north = 0.0;
        double south = 1.0;
        for (BlockPos cell = pos; cell.getY() <= Math.max(top, pos.getY()); cell = cell.above()) {
            var shape = level.getBlockState(cell).getCollisionShape(level, cell);
            if (shape.isEmpty()) {
                continue;
            }
            if (shape.min(Direction.Axis.X) > 0.5) {
                east = Math.min(east, shape.min(Direction.Axis.X));
            } else if (shape.max(Direction.Axis.X) < 0.5) {
                west = Math.max(west, shape.max(Direction.Axis.X));
            }
            if (shape.min(Direction.Axis.Z) > 0.5) {
                south = Math.min(south, shape.min(Direction.Axis.Z));
            } else if (shape.max(Direction.Axis.Z) < 0.5) {
                north = Math.max(north, shape.max(Direction.Axis.Z));
            }
        }
        return new Vec3(pos.getX() + (west + east) * 0.5, pos.getY(), pos.getZ() + (north + south) * 0.5);
    }

    /** To exactly this point on the floor, because the hole there is hardly wider than himself. */
    private void slideTo(Vec3 middle) {
        Vec3 slides = this.player.getDeltaMovement().scale(SLIDE);
        Vec3 stops = this.player.position().add(slides.x, 0.0, slides.z);
        Vec3 left = new Vec3(middle.x - stops.x, 0.0, middle.z - stops.z);
        if (left.lengthSqr() < 0.07 * 0.07) {
            this.legs.stand();
        } else {
            this.legs.walk((float) (Mth.atan2(left.z, left.x) * Mth.RAD_TO_DEG) - 90.0F, false, false, false);
        }
    }

    private void walk(Path.Step step, BlockPos pos, BlockPos before, boolean hurry, boolean sneak) {
        Vec3 middle = Vec3.atBottomCenterOf(pos);
        if (step.kind() == Path.Kind.DOWN && this.player.onGround()) {
            Vec3 hole = this.shaft(pos, before.getY() - 1);
            if (!hole.equals(middle) && this.flatDistance(hole) < 0.7) {
                // Onto a ladder
                this.slideTo(hole);
                return;
            }
        }
        // Beside an open door or trapdoor there is hardly more room than he needs
        Vec3 target = this.shaft(pos, pos.getY() + 1);
        boolean narrow = !target.equals(middle);
        int straight = this.straightAhead();
        if (straight > 0 && step.kind() == Path.Kind.WALK && !narrow) {
            target = Vec3.atBottomCenterOf(this.path.get(this.index + Math.min(straight, 3)).pos());
        }
        boolean hangs = this.sinceProgress > 12 || this.lingers > 16;
        boolean careful = (hangs || narrow) && step.kind() != Path.Kind.LEAP;
        if (careful && !narrow) {
            // He hangs at a corner, so he goes exactly where the next step is, and not a few steps ahead
            target = middle;
        }
        // He runs where he looks. Usually that is a few steps ahead, but beside a wall it has to be exactly the right way.
        Path.Step ahead = this.path.get(Math.min(this.path.size() - 1, this.index + 3));
        this.legs.look((careful || this.player.horizontalCollision ? target : Vec3.atBottomCenterOf(ahead.pos())).add(0.0, 1.5, 0.0), 22.0F);
        float direction = this.legs.yawTo(target);
        double distance = this.flatDistance(target);
        boolean jump = false;
        boolean sprint = hurry;
        switch (step.kind()) {
            case UP -> jump = this.player.onGround() && this.flatDistance(Vec3.atBottomCenterOf(pos)) < 1.35 && this.player.getY() < pos.getY() - 0.1;
            case LEAP -> {
                Vec3 edge = Vec3.atBottomCenterOf(before);
                double gone = Math.max(Math.abs(this.player.getX() - edge.x), Math.abs(this.player.getZ() - edge.z));
                jump = this.player.onGround() && gone > 0.35;
                sprint = true;
                sneak = false;
            }
            case DOWN -> sprint = hurry && pos.getY() >= before.getY() - 1;
            // On open ground sprinting with jumps is the fastest way to travel. A jump carries him up to five blocks.
            default -> jump = hurry && straight >= 6 && this.player.isSprinting() && this.player.onGround() && this.roomToJump(straight);
        }
        if (this.player.horizontalCollision && this.player.onGround() && distance > 0.3 && hangs && this.roomToJump(0)) {
            // Most of the time it is enough to slide along the wall, and in the air he hardly gets to the side. In front of a door he
            // would only bump his head.
            jump = true;
        }
        if (this.player.isInWater()) {
            jump = true;
        }
        this.legs.walk(direction, jump, sprint, sneak);
    }

    /** How many further steps lead in the same direction on the same level. */
    private int straightAhead() {
        int size = this.path.size();
        if (this.index + 1 >= size) {
            return 0;
        }
        BlockPos first = this.path.get(this.index).pos();
        BlockPos second = this.path.get(this.index + 1).pos();
        int dx = second.getX() - first.getX();
        int dz = second.getZ() - first.getZ();
        int count = 0;
        for (int i = this.index + 1; i < size && count < 7; i++) {
            Path.Step step = this.path.get(i);
            BlockPos last = this.path.get(i - 1).pos();
            if (step.kind() != Path.Kind.WALK || step.pos().getX() - last.getX() != dx || step.pos().getZ() - last.getZ() != dz
                    || step.pos().getY() != last.getY()) {
                break;
            }
            count++;
        }
        return count;
    }

    private boolean roomToJump(int steps) {
        Level level = this.player.level();
        for (int i = 0; i <= Math.min(steps, 5); i++) {
            BlockPos here = this.path.get(this.index + i).pos();
            BlockPos above = here.above(2);
            boolean narrow = !this.shaft(here, here.getY()).equals(Vec3.atBottomCenterOf(here));
            if (narrow || !level.getBlockState(above).getCollisionShape(level, above).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private void climb(BlockPos pos) {
        Vec3 middle = this.shaft(pos, Mth.floor(this.player.getY() - 0.01));
        this.legs.look(middle.add(0.0, 2.0, 0.0), 20.0F);
        boolean up = pos.getY() > this.player.getY() + 0.1;
        boolean centered = this.flatDistance(middle) < 0.25;
        if (!up && this.player.onGround()) {
            this.slideTo(middle);
        } else if (centered) {
            this.legs.press(0, 0, up, false, false);
        } else {
            this.legs.walk(this.legs.yawTo(middle), up, false, false);
        }
    }

    private void swim(BlockPos pos, boolean hurry) {
        if (hurry && this.crawl(pos)) {
            return;
        }
        Vec3 target = Vec3.atBottomCenterOf(pos);
        boolean down = pos.getY() < this.player.getY() - 0.8;
        boolean up = pos.getY() > this.player.getY() - 0.2 || this.player.getAirSupply() < 80;
        this.legs.look(target.add(0.0, 0.8, 0.0), 20.0F);
        // A narrow hole needs more care. And whoever sneaks on the ground never falls over its edge.
        if (this.flatDistance(target) < (down ? 0.15 : 0.25)) {
            this.legs.press(0, 0, up && !down, false, down && !this.player.onGround());
        } else if (down && this.player.onGround()) {
            this.legs.walk(this.legs.yawTo(target), false, false, false);
        } else {
            this.legs.walk(this.legs.yawTo(target), up && !down || !this.player.isUnderWater() && !down, hurry && !this.gasping, false);
        }
    }

    /** With the sprint key a player swims twice as fast, but only while his head is under water. He comes up to breathe. */
    private boolean crawl(BlockPos pos) {
        int air = this.player.getAirSupply();
        this.gasping = air < (this.gasping ? this.player.getMaxAirSupply() - 10 : OUT_OF_BREATH);
        if (this.gasping || this.swimsAhead() < 4 || this.player.getFoodData().getFoodLevel() <= 6) {
            return false;
        }
        float yaw = this.legs.yawTo(Vec3.atBottomCenterOf(pos));
        if (!this.player.isUnderWater()) {
            this.legs.turn(yaw, 40.0F, 25.0F);
            this.legs.press(1, 0, false, false, true);
            return true;
        }
        // Keeps his eyes just below the surface
        double tooHigh = this.player.getEyeY() - (pos.getY() + 0.45);
        this.legs.turn(yaw, (float) Mth.clamp(tooHigh * 50.0, -35.0, 35.0), 25.0F);
        this.legs.press(1, 0, false, true, false);
        return true;
    }

    /** How many of the next steps are in water that is deep enough to dive. */
    private int swimsAhead() {
        int count = 0;
        while (count < 6 && this.path != null && this.index + count < this.path.size() && this.path.get(this.index + count).kind() == Path.Kind.SWIM
                && this.isDeep(this.path.get(this.index + count).pos())) {
            count++;
        }
        return count;
    }

    /** In a brook that only reaches up to his knees nobody gets his head under water, no matter how long he tries. */
    private boolean isDeep(BlockPos pos) {
        Level level = this.player.level();
        return level.getFluidState(pos).is(FluidTags.WATER) && (level.getFluidState(pos.below()).is(FluidTags.WATER) || level.getFluidState(pos.above()).is(FluidTags.WATER));
    }

    // ------------------------------------------------------------------ Doors, digging, building

    private boolean openDoor(BlockPos pos) {
        for (BlockPos cell : new BlockPos[]{pos, pos.above(), Hunter.cell(this.player)}) {
            BlockState state = this.player.level().getBlockState(cell);
            boolean closed = (state.getBlock() instanceof DoorBlock || state.getBlock() instanceof FenceGateBlock)
                    && !state.getValue(BlockStateProperties.OPEN);
            if (closed) {
                Vec3 center = Vec3.atCenterOf(cell);
                this.legs.look(center, 40.0F);
                if (this.player.getEyePosition().distanceTo(center) < 3.0 && this.doorPause == 0) {
                    this.hands.touch(cell);
                    this.doorPause = 12;
                }
                if (this.flatDistance(center) > 1.6) {
                    this.legs.walk(this.legs.yawTo(center), false, false, false);
                } else {
                    this.legs.stand();
                }
                return true;
            }
        }
        return false;
    }

    private boolean blocks(BlockPos pos) {
        Level level = this.player.level();
        BlockState state = level.getBlockState(pos);
        if (state.is(Blocks.POWDER_SNOW) || state.is(Blocks.COBWEB)) {
            return true;
        }
        if (state.isAir() || state.getBlock() instanceof DoorBlock || state.getBlock() instanceof FenceGateBlock || state.is(BlockTags.CLIMBABLE)) {
            return false;
        }
        var shape = state.getCollisionShape(level, pos);
        return !shape.isEmpty() && shape.max(Direction.Axis.Y) > 0.6;
    }

    /** A slab or deep snow. His head is higher there. */
    private boolean raised(BlockPos pos) {
        Level level = this.player.level();
        var shape = level.getBlockState(pos).getCollisionShape(level, pos);
        return !shape.isEmpty() && shape.max(Direction.Axis.Y) > 0.2 && shape.max(Direction.Axis.Y) <= 0.6;
    }

    /** Whether this can be the block he wanted to build. An open trapdoor or a glass pane is something, but not that. */
    private boolean carries(BlockPos pos) {
        Level level = this.player.level();
        return level.getBlockState(pos).isFaceSturdy(level, pos, Direction.UP, SupportType.RIGID);
    }

    private boolean floorMissing(BlockPos pos) {
        Level level = this.player.level();
        return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    /** Digs whatever is in the way of this step. Returns true while he is busy with it. */
    private boolean makeRoom(Path.Step step, BlockPos before) {
        BlockPos pos = step.pos();
        List<BlockPos> cells = new ArrayList<>(4);
        switch (step.kind()) {
            case UP -> {
                cells.add(before.above(2));
                if (this.raised(pos)) {
                    cells.add(pos.above(2));
                }
                cells.add(pos.above());
                cells.add(pos);
            }
            case RAFT -> {
            }
            case PILLAR -> cells.add(before.above(2));
            case CLIMB -> {
                cells.add(pos.above());
                cells.add(pos);
            }
            case DOWN -> {
                if (this.raised(before)) {
                    cells.add(before.above(2));
                    cells.add(new BlockPos(pos.getX(), before.getY() + 2, pos.getZ()));
                }
                cells.add(new BlockPos(pos.getX(), before.getY() + 1, pos.getZ()));
                cells.add(new BlockPos(pos.getX(), before.getY(), pos.getZ()));
            }
            case DIG_DOWN -> cells.add(new BlockPos(pos.getX(), before.getY() - 1, pos.getZ()));
            default -> {
                if (before.getY() == pos.getY() && (this.raised(pos) || this.raised(before))) {
                    cells.add(before.above(2));
                    cells.add(pos.above(2));
                }
                cells.add(pos.above());
                cells.add(pos);
            }
        }
        BlockPos sweep = this.sweeps(step, before);
        if (sweep != null) {
            cells.add(0, sweep);
        }
        boolean column = pos.getX() == before.getX() && pos.getZ() == before.getZ();
        for (BlockPos cell : cells) {
            BlockState state = this.player.level().getBlockState(cell);
            // Where a new block has to go, an open trapdoor is as much in the way as a closed one
            boolean builds = step.kind() == Path.Kind.PILLAR && cell.equals(before);
            if (Terrain.isHatch(state) && !builds && this.passesHatch(cell, state, before, column)) {
                if (!column || state.getValue(TrapDoorBlock.OPEN)) {
                    continue;
                }
                this.openHatch(cell);
                return true;
            }
            if (cell.equals(sweep) || this.blocks(cell)) {
                if (this.careful) {
                    // Somebody has just put it there. He looks for another way.
                    this.refusals++;
                    this.failures++;
                    if (NemesisConfig.DEBUG.get()) {
                        ProjectNemesis.LOGGER.info("{} at {}: something is in the way to {}. {}", this.player.getGameProfile().getName(), this.player.position(), step, this.describe(cell));
                    }
                    this.stop();
                    return true;
                }
                Vec3 center = Vec3.atCenterOf(cell);
                if (this.player.getEyePosition().distanceTo(center) > 4.3) {
                    return false;
                }
                this.working = true;
                this.allowed = DIG_TICKS;
                this.legs.stand();
                if (this.player.isInWater()) {
                    // With his feet on the ground he digs five times as fast as floating
                    double above = this.player.getY() - before.getY();
                    boolean floats = this.floorMissing(before.below());
                    this.legs.press(0, 0, floats || above < -0.3, false, !floats && above > 0.05);
                }
                if (this.hands.dig(cell)) {
                    this.sinceProgress = 0;
                }
                return true;
            }
        }
        return false;
    }

    /** Whether a trapdoor only has to be open, and need not be broken, so that he gets through. */
    private boolean passesHatch(BlockPos cell, BlockState state, BlockPos before, boolean column) {
        if (column) {
            return true;
        }
        // From the side he only gets into an open one, and not through the upright door itself
        BlockPos from = new BlockPos(before.getX(), cell.getY(), before.getZ());
        return state.getValue(TrapDoorBlock.OPEN) && !cell.relative(Terrain.panel(state)).equals(from);
    }

    /** He stays where he is, on the ladder or on the trapdoor itself, and clicks it. */
    private void openHatch(BlockPos cell) {
        Vec3 center = Vec3.atCenterOf(cell);
        if (this.player.getEyePosition().distanceTo(center) >= 4.0) {
            // He is not where he should be to open it
            this.stop();
            this.plannedAt = -100;
            return;
        }
        this.working = true;
        this.legs.look(center, 45.0F);
        this.legs.press(0, 0, false, false, this.player.onClimbable());
        if (this.doorPause == 0) {
            this.hands.touch(cell);
            this.doorPause = 12;
            this.sinceProgress = 0;
        }
    }

    /**
     * Something small that is in the way of this step although one could walk over it: nobody gets up, down or a block under
     * his feet through a slab or a carpet. Null if there is nothing.
     */
    @Nullable
    private BlockPos sweeps(Path.Step step, BlockPos before) {
        BlockPos pos = step.pos();
        if (step.kind() == Path.Kind.PILLAR) {
            return this.cluttered(before) ? before : this.low(pos.above()) ? pos.above() : null;
        }
        boolean column = pos.getX() == before.getX() && pos.getZ() == before.getZ();
        if (!column || pos.getY() == before.getY()) {
            return null;
        }
        BlockPos lid = pos.getY() < before.getY() ? before : pos.above();
        return this.low(lid) ? lid : null;
    }

    /** Whether something lies there that one walks over, like a slab, a carpet or a closed trapdoor. */
    private boolean low(BlockPos pos) {
        Level level = this.player.level();
        var shape = level.getBlockState(pos).getCollisionShape(level, pos);
        return !shape.isEmpty() && shape.max(Direction.Axis.Y) <= 0.6;
    }

    /** Whether there is something that leaves no room for a new block, and is no such block itself. */
    private boolean cluttered(BlockPos pos) {
        Level level = this.player.level();
        BlockState state = level.getBlockState(pos);
        return this.low(pos) || !state.canBeReplaced() && !state.isFaceSturdy(level, pos, Direction.UP);
    }

    /**
     * Cuts the cobweb he hangs in, or shovels away the powder snow around him. Nobody gets anywhere before that.
     *
     * @return true while he is busy with it
     */
    public boolean cutFree() {
        // It is enough if it touches him at one side
        AABB box = this.player.getBoundingBox().deflate(1.0E-3);
        for (BlockPos pos : BlockPos.betweenClosed(Mth.floor(box.minX), Mth.floor(box.minY), Mth.floor(box.minZ), Mth.floor(box.maxX), Mth.floor(box.maxY), Mth.floor(box.maxZ))) {
            BlockState state = this.player.level().getBlockState(pos);
            if (state.is(Blocks.COBWEB) || state.is(Blocks.POWDER_SNOW) && NemesisConfig.DIGGING.get()) {
                this.legs.press(0, 0, false, false, false);
                this.hands.dig(pos.immutable());
                return true;
            }
        }
        return false;
    }

    /** He was pushed or has fallen off what he is building, or he has no blocks left. Then this plan does not fit anymore. */
    private boolean isOver(BlockPos before) {
        boolean there = !this.player.onGround() || this.player.getY() > before.getY() - 0.6 && this.flatDistance(Vec3.atBottomCenterOf(before)) < 1.5;
        if (there && this.hands.backpack().blockCount() > 0) {
            return false;
        }
        this.stop();
        this.plannedAt = -100;
        return true;
    }

    private void build() {
        this.working = true;
        this.allowed = BUILD_TICKS;
    }

    private void bridge(BlockPos before, BlockPos pos) {
        if (this.isOver(before)) {
            return;
        }
        this.build();
        Vec3 edge = Vec3.atBottomCenterOf(before);
        Direction side = Direction.getNearest(pos.getX() - before.getX(), 0.0F, pos.getZ() - before.getZ());
        double gone = (this.player.getX() - edge.x) * side.getStepX() + (this.player.getZ() - edge.z) * side.getStepZ();
        // On a path or an enchanting table his feet are lower than the upper side of the new block, so they must not be in its way
        boolean low = this.player.getY() < before.getY() - 0.01;
        if (gone < (low ? 0.05 : 0.25) || low && gone > 0.19) {
            // Sneaks to the edge, so he does not fall
            this.legs.look(Vec3.atCenterOf(pos.below()), 30.0F);
            this.legs.walk(this.legs.yawTo(Vec3.atBottomCenterOf(low && gone > 0.19 ? before : pos)), false, false, true);
            return;
        }
        this.legs.press(0, 0, false, false, true);
        if (!this.hands.place(before.below(), side)) {
            this.failures++;
            this.stop();
        } else {
            this.sinceProgress = 0;
        }
    }

    /** Puts a block into the water, right here or around a corner, while he floats next to it. */
    private void raft(BlockPos before, BlockPos cell) {
        this.build();
        Vec3 place = Vec3.atBottomCenterOf(before);
        if (this.flatDistance(place) > 0.18) {
            this.legs.walk(this.legs.yawTo(place), true, false, false);
            if (this.flatDistance(place) > 0.4) {
                return;
            }
        } else {
            this.legs.press(0, 0, true, false, false);
        }
        if (this.player.tickCount % 5 != 0) {
            return;
        }
        if (this.placeInto(cell)) {
            this.sinceProgress = 0;
            return;
        }
        for (Direction side : Direction.values()) {
            BlockPos first = cell.relative(side);
            if (!first.equals(before) && this.floorMissing(first) && !first.equals(before.above()) && this.placeInto(first)) {
                this.sinceProgress = 0;
                return;
            }
        }
        this.failures++;
        this.stop();
    }

    /** Clicks something solid next to this place, so that the new block appears here. */
    private boolean placeInto(BlockPos cell) {
        for (Direction side : Direction.values()) {
            BlockPos against = cell.relative(side);
            if (!this.floorMissing(against) && this.hands.place(against, side.getOpposite())) {
                return true;
            }
        }
        return false;
    }

    private void pillar(BlockPos before) {
        if (this.isOver(before) || this.leavesItToOthers(before)) {
            return;
        }
        this.build();
        this.tower = before;
        boolean shared = this.isShared(before);
        Vec3 middle = Vec3.atBottomCenterOf(before);
        this.legs.look(Vec3.atCenterOf(before.below()), 40.0F);
        if (this.flatDistance(middle) > (shared ? 0.4 : 0.22) && this.player.onGround()) {
            this.legs.walk(this.legs.yawTo(middle), false, false, true);
            return;
        }
        this.legs.press(0, 0, !shared || this.hopsNow(), false, false);
        if (this.player.getY() > before.getY() + 1.0 && this.floorMissing(before)) {
            if (this.hands.place(before.below(), Direction.UP)) {
                this.sinceProgress = 0;
            }
        }
    }

    // ------------------------------------------------------------------ Others who build

    private Stream<Navigator> neighbors() {
        return Rivals.get(this.player.server).bodies().stream()
                .filter(other -> other != this.player && other.isAlive() && other.level() == this.player.level() && other.distanceToSqr(this.player) < NEIGHBORS * NEIGHBORS)
                .map(other -> other.nemesisBrain().hunter().navigator());
    }

    /** So that everybody else looks for his own place for a tower. */
    private void markTowers(Terrain terrain) {
        for (int i = this.index; this.path != null && i < this.path.size(); i++) {
            if (this.path.get(i).kind() == Path.Kind.PILLAR) {
                terrain.crowd(this.path.get(i).pos());
            }
        }
    }

    private boolean buildsIn(BlockPos pos) {
        return this.tower != null && this.tower.getX() == pos.getX() && this.tower.getZ() == pos.getZ();
    }

    /**
     * Somebody else has already begun to build here, so he thinks again. If there is no better place for him, for example in a
     * narrow shaft, he joins him.
     */
    private boolean leavesItToOthers(BlockPos before) {
        int now = this.player.tickCount;
        if (this.buildsIn(before) || now < this.sharesUntil || this.neighbors().noneMatch(other -> other.buildsIn(before))) {
            return false;
        }
        this.sharesUntil = now + SHARE_TICKS;
        this.stop();
        this.plannedAt = -100;
        return true;
    }

    /** Whether somebody is in the place where the next block has to go. */
    private boolean isShared(BlockPos pos) {
        AABB column = new AABB(pos).deflate(0.01, 0.0, 0.01).expandTowards(0.0, 1.0, 0.0);
        return !this.player.level().getEntitiesOfClass(LivingEntity.class, column, other -> other != this.player && other.isAlive() && !other.isSpectator()).isEmpty();
    }

    /** All of them count the same ticks, so all of them are in the air at the same time. Then one of them places the block for everybody. */
    private boolean hopsNow() {
        return this.player.server.getTickCount() % HOP_TICKS == 0;
    }
}

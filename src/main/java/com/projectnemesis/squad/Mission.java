package com.projectnemesis.squad;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.hunt.Hunter;
import com.projectnemesis.hunt.Navigator;
import com.projectnemesis.hunt.Shelter;
import com.projectnemesis.hunt.Spots;
import com.projectnemesis.hunt.Survivor;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Translates the order of one Nemesis into what matters at this moment: somebody to go after, somebody to stay with, or a
 * place to be. It also decides who is an enemy. How he gets there and how he fights is none of its business.
 */
public final class Mission {
    /** So long he remembers who has attacked him or his friends. */
    private static final int GRUDGE_TICKS = 300;
    /** A bodyguard does not go further away than this from the one he guards. */
    private static final double LEASH = 26.0;
    /** Whoever comes this close to a treasure means trouble. */
    private static final double INTRUDER = 14.0;
    /** One of the guards always stays this close to it, so nobody can lure all of them away. */
    private static final double KEEPER = 8.0;
    /** But nobody is chased further than this from it. */
    private static final double CHASE = 30.0;
    /** From here on they are at the treasure of the others. Before that they wait for each other. */
    private static final double ASSAULT = 20.0;
    private static final int MAX_WAITING = 20 * 10;
    /** So often a guard goes to the next place. */
    private static final int PATROL_TICKS = 20 * 9;
    /** Bodyguards who are left behind further than this catch up like tamed wolves do. */
    private static final double LEFT_BEHIND = 48.0;
    private static final int UPDATE_TICKS = 5;

    /**
     * A place to be.
     *
     * @param look what to keep an eye on while he is there, null to look around
     */
    public record Post(ServerLevel level, BlockPos pos, double radius, boolean hurry, Hunter.Activity activity, @Nullable Vec3 look) {
    }

    private final NemesisPlayer body;
    private final Rival rival;
    private final Survivor survivor;
    private final Map<UUID, Integer> grudges = new HashMap<>();
    private Order order = Order.HUNT;
    @Nullable
    private LivingEntity prey;
    @Nullable
    private LivingEntity ward;
    @Nullable
    private Treasure treasure;
    /** His part of the plan if it is about treasures, see {@link Captain}. */
    @Nullable
    private Captain.Role role;
    /** He works on the treasure as soon as he can reach it. */
    private boolean takes;
    @Nullable
    private Post post;
    private boolean runs;
    private boolean onRoute;
    /** So long he has been waiting for the others. */
    private int waited;
    /** Where the one he guards was a moment ago, and since when he has not moved, in ticks. */
    private Vec3 wardAt = Vec3.ZERO;
    private int wardRests;
    /** So long he waits before he looks for a way to him again. */
    private int outside;
    /** Around here he spends his time while there is nothing to do. */
    @Nullable
    private GlobalPos home;
    private int behind;
    private List<LivingEntity> friends = List.of();

    public Mission(NemesisPlayer body, Rival rival) {
        this.body = body;
        this.rival = rival;
        this.survivor = new Survivor(body, this);
    }

    private Squads squads() {
        return Squads.get(this.body.server);
    }

    public Order order() {
        return this.order;
    }

    /** Whom he goes after. */
    @Nullable
    public LivingEntity prey() {
        return this.prey;
    }

    @Nullable
    public Post post() {
        return this.post;
    }

    /** He follows a way somebody has drawn for him. Nothing on both sides of it matters. */
    public boolean onRoute() {
        return this.onRoute;
    }

    /** He has something better to do than to fight, for example to bring a treasure home. */
    public boolean runs() {
        return this.runs;
    }

    /** What he does in the plan of his team, null if it is not about treasures. */
    @Nullable
    public Captain.Role role() {
        return this.role;
    }

    @Nullable
    public BlockPos home() {
        return this.home == null || this.home.dimension() != this.body.level().dimension() ? null : this.home.pos();
    }

    /** Everybody on his side who is close enough to matter. */
    public List<LivingEntity> friends() {
        return this.friends;
    }

    public Survivor survivor() {
        return this.survivor;
    }

    // ------------------------------------------------------------------ Every tick

    public void tick() {
        if (this.body.tickCount % UPDATE_TICKS == 0 || this.prey != null && (this.prey.isRemoved() || !this.prey.isAlive())) {
            this.update();
        }
        if (this.takes && this.treasure != null && this.treasure.state() == Treasure.State.HOME && this.reaches(this.treasure)) {
            this.squads().treasures().work(this.treasure, this.body);
        }
    }

    private void update() {
        int now = this.body.tickCount;
        this.grudges.values().removeIf(until -> until < now);
        Order before = this.order;
        this.order = this.squads().orderOf(this.rival);
        if (this.home == null || !this.order.equals(before)) {
            this.home = this.order.place() != null ? this.order.place() : GlobalPos.of(this.body.level().dimension(), Hunter.cell(this.body));
        }
        LivingEntity old = this.prey;
        this.prey = null;
        this.ward = null;
        this.treasure = null;
        this.role = null;
        this.takes = false;
        this.post = null;
        this.runs = false;
        this.friends = this.findFriends();
        if (this.order.duty() != Duty.SURVIVE) {
            this.survivor.stop();
        }
        this.onRoute = this.followsRoute();
        switch (this.onRoute ? Duty.REST : this.order.duty()) {
            case HUNT -> this.hunt(old);
            case BATTLE -> this.battle(old);
            case ATTACK -> this.attack();
            case GUARD -> this.guard(old);
            case PROTECT, STEAL, TREASURES -> this.treasures(old);
            case SURVIVE -> this.survive(old);
            case REST -> { }
        }
        if (this.prey == null && !this.runs && !this.onRoute) {
            this.prey = this.closest(old, this.grudges.keySet().stream().map(this.squads()::find).toList(), LEASH);
        }
        if (this.prey != null && this.order.place() == null) {
            // Wherever he ends up, that is where he stays afterwards
            this.home = GlobalPos.of(this.body.level().dimension(), Hunter.cell(this.body));
        }
    }

    /**
     * Somebody has drawn a way for him. This comes before everything else, only who attacks him or stands in his way makes him
     * stop for a moment.
     *
     * @return false if there is none, or if it has just come to its end
     */
    private boolean followsRoute() {
        Route route = this.rival.route();
        ServerLevel level = route == null ? null : this.body.server.getLevel(route.dimension());
        if (level == null) {
            this.rival.setRoute(null, 0);
            return false;
        }
        int step = this.rival.step();
        BlockPos next = route.points().get(step);
        boolean last = step == route.points().size() - 1;
        boolean there = level == this.body.level() && Math.abs(this.body.getY() - next.getY()) < 2.6
                && Vec3.atBottomCenterOf(next).subtract(this.body.position()).horizontalDistance() < (last ? 1.0 : 1.7);
        boolean given = this.body.nemesisBrain().hunter().navigator().failures() > 5;
        if (there || given && !(last && route.end() == Route.End.STAY)) {
            if (!last || route.end() == Route.End.LOOP) {
                this.rival.setRoute(route, last ? 0 : step + 1);
                this.body.nemesisBrain().hunter().navigator().startOver();
                next = route.points().get(this.rival.step());
            } else if (route.end() == Route.End.CARRY_ON) {
                this.rival.setRoute(null, 0);
                this.home = GlobalPos.of(level.dimension(), next);
                this.squads().changed();
                return false;
            }
        }
        this.home = GlobalPos.of(level.dimension(), next);
        this.post = new Post(level, next, 1.0, route.runs() && !there, Hunter.Activity.ON_ROUTE, null);
        return true;
    }

    private List<LivingEntity> findFriends() {
        List<LivingEntity> found = new ArrayList<>();
        Squads squads = this.squads();
        for (ServerPlayer player : this.body.serverLevel().players()) {
            boolean here = player != this.body && player.isAlive() && !player.isSpectator() && player.distanceToSqr(this.body) < 32.0 * 32.0;
            if (here && squads.friends(this.body, player) && !(player instanceof NemesisPlayer other && !squads.awake(other.rival()))) {
                found.add(player);
            }
        }
        return found;
    }

    /** The one he has already chosen counts as closer than he is, so he does not change his mind all the time. */
    @Nullable
    private LivingEntity closest(@Nullable LivingEntity old, List<? extends LivingEntity> candidates, double within) {
        LivingEntity best = null;
        double bestDistance = within;
        for (LivingEntity candidate : candidates) {
            if (candidate == null || candidate.level() != this.body.level() || !this.body.canFight(candidate)) {
                continue;
            }
            double distance = candidate.distanceTo(this.body) * (candidate == old ? 0.7 : 1.0);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = candidate;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ Hunting players

    private void hunt(@Nullable LivingEntity old) {
        if (!NemesisConfig.HUNTING.get()) {
            return;
        }
        double bestDistance = Double.MAX_VALUE;
        for (ServerPlayer player : this.body.server.getPlayerList().getPlayers()) {
            if (this.order.target() != null && !this.order.isAbout(player.getUUID()) || !this.huntable(player)) {
                continue;
            }
            double distance = player.level() == this.body.level() ? player.distanceTo(this.body) : 1.0E6;
            distance *= player == old ? 0.6 : 1.0;
            distance *= this.grudges.containsKey(player.getUUID()) ? 0.5 : 1.0;
            if (distance < bestDistance) {
                bestDistance = distance;
                this.prey = player;
            }
        }
    }

    /** Somebody in creative mode cannot be hurt, so nobody runs after him. */
    private boolean huntable(ServerPlayer player) {
        return !(player instanceof NemesisPlayer) && player.isAlive() && !player.isSpectator() && !player.isCreative()
                && !this.rival.atPeaceWith(player.getUUID(), this.body.server.overworld().getGameTime()) && !this.squads().friends(this.body, player);
    }

    // ------------------------------------------------------------------ Team against team

    private void battle(@Nullable LivingEntity old) {
        double bestDistance = Double.MAX_VALUE;
        for (ServerPlayer player : this.body.server.getPlayerList().getPlayers()) {
            if (!this.combatant(player)) {
                continue;
            }
            double distance = player.level() == this.body.level() ? player.distanceTo(this.body) * (player == old ? 0.7 : 1.0) : 1.0E6;
            if (distance < bestDistance) {
                bestDistance = distance;
                this.prey = player;
            }
        }
        if (this.prey == null) {
            this.goHome(Hunter.Activity.WAITING);
        }
    }

    /** Players who belong to no team are left alone. */
    private boolean combatant(LivingEntity other) {
        if (!(other instanceof ServerPlayer player) || !this.body.canFight(other)) {
            return false;
        }
        Match match = this.squads().match();
        if (match != null && match.takesPart(this.rival)) {
            return match.plays(player.getUUID());
        }
        return player instanceof NemesisPlayer || this.squads().ofPlayer(player.getUUID()) != null;
    }

    /** Back to the base of his team, if it has one. */
    private void goHome(Hunter.Activity activity) {
        Squad squad = this.squads().of(this.rival);
        GlobalPos base = squad == null ? null : squad.base();
        ServerLevel level = base == null ? null : this.body.server.getLevel(base.dimension());
        if (level != null) {
            this.home = base;
            if (level != this.body.level() || !base.pos().closerToCenterThan(this.body.position(), 12.0)) {
                this.post = new Post(level, base.pos(), 4.0, false, activity, null);
            }
        }
    }

    // ------------------------------------------------------------------ One target for all

    private void attack() {
        LivingEntity target = this.squads().find(this.order.target());
        if (target != null && target.isAlive() && this.body.canFight(target)) {
            this.prey = target;
        }
    }

    // ------------------------------------------------------------------ Bodyguard

    private void guard(@Nullable LivingEntity old) {
        this.ward = this.squads().find(this.order.target());
        if (this.ward == null || !this.ward.isAlive()) {
            return;
        }
        ServerLevel level = (ServerLevel) this.ward.level();
        if (this.catchUp(level)) {
            return;
        }
        this.prey = this.closest(old, this.threats(this.ward), LEASH * 2.0);
        BlockPos ground = Hunter.ground(this.ward);
        this.home = GlobalPos.of(level.dimension(), ground);
        this.wardRests = this.wardAt.distanceToSqr(this.ward.position()) < 0.04 ? this.wardRests + UPDATE_TICKS : 0;
        this.wardAt = this.ward.position();
        double distance = this.body.level() == level ? this.body.distanceTo(this.ward) : 1.0E6;
        Navigator navigator = this.body.nemesisBrain().hunter().navigator();
        if (this.outside <= 0 && distance < 13.0 && navigator.failures() > 2) {
            // There is no way in, so he waits here and tries again later
            this.outside = 20 * 6;
        }
        if (this.outside > 0) {
            this.outside -= UPDATE_TICKS;
            if (this.outside <= 0 || distance > 15.0) {
                this.outside = 0;
                navigator.startOver();
            }
            this.post = new Post(level, Hunter.cell(this.body), 2.0, false, Hunter.Activity.GUARDING, this.ward.getEyePosition());
            return;
        }
        if (this.wardRests >= 30) {
            // Everybody has his own place around him and keeps an eye on his side
            List<NemesisPlayer> guards = this.colleagues();
            List<BlockPos> ring = this.squads().captain().ring(this.ward.getUUID(), level, ground, 2.0, guards.size() > 4 ? 6.5 : 4.5, guards.size());
            int index = guards.indexOf(this.body);
            if (index >= 0 && index < ring.size()) {
                BlockPos spot = ring.get(index);
                this.post = new Post(level, spot, 1.1, distance > 7.0, Hunter.Activity.GUARDING, outwards(this.ward.position(), spot));
                return;
            }
        }
        this.post = distance < 6.0 ? new Post(level, Hunter.cell(this.body), 2.0, false, Hunter.Activity.GUARDING, null)
                : new Post(level, ground, 3.5, true, Hunter.Activity.GUARDING, null);
    }

    /** What somebody looks at who stands there and watches out for everybody in the middle. */
    private static Vec3 outwards(Vec3 middle, BlockPos spot) {
        Vec3 way = Vec3.atBottomCenterOf(spot).subtract(middle).multiply(1.0, 0.0, 1.0);
        return Vec3.atCenterOf(spot).add(way.lengthSqr() < 0.01 ? new Vec3(20.0, 1.0, 0.0) : way.normalize().scale(20.0).add(0.0, 1.0, 0.0));
    }

    /** All who guard the same person, always in the same order. */
    private List<NemesisPlayer> colleagues() {
        return this.squads().rivals().bodies().stream().filter(other -> {
            Order theirs = this.squads().orderOf(other.rival());
            return theirs.duty() == this.order.duty() && java.util.Objects.equals(theirs.target(), this.order.target()) && this.squads().awake(other.rival())
                    && (this.order.target() != null || other.rival().squad() == this.rival.squad());
        }).sorted(Comparator.comparing(other -> other.rival().id())).toList();
    }

    /** Whoever has attacked him, is about to do it, or has been attacked by him. */
    private List<LivingEntity> threats(LivingEntity ward) {
        List<LivingEntity> found = new ArrayList<>();
        LivingEntity attacker = ward.getLastHurtByMob();
        if (attacker != null && ward.tickCount - ward.getLastHurtByMobTimestamp() < 200) {
            found.add(attacker);
        }
        LivingEntity victim = ward.getLastHurtMob();
        if (victim != null && ward.tickCount - ward.getLastHurtMobTimestamp() < 160 && !(victim instanceof Animal) && !(victim instanceof AbstractVillager)) {
            found.add(victim);
        }
        found.addAll(ward.level().getEntitiesOfClass(Mob.class, ward.getBoundingBox().inflate(LEASH, 12.0, LEASH), mob -> this.means(mob, ward)));
        for (NemesisPlayer other : this.squads().rivals().bodies()) {
            if (other.level() == ward.level() && other.distanceTo(ward) < 40.0F && (other.nemesisBrain().prey() == ward || other.nemesisBrain().target() == ward)) {
                found.add(other);
            }
        }
        this.grudges.keySet().stream().map(this.squads()::find).filter(java.util.Objects::nonNull).forEach(found::add);
        found.removeIf(other -> other.distanceTo(ward) > (other == attacker ? LEASH * 1.8 : LEASH));
        return found;
    }

    /** Whether a mob goes for somebody or for one of his guards. */
    private boolean means(Mob mob, LivingEntity ward) {
        LivingEntity target = mob.getTarget();
        return target != null && (target == ward || target == this.body || this.friends.contains(target));
    }

    /** Nobody can keep up with somebody who flies or takes a portal. */
    private boolean catchUp(ServerLevel level) {
        double distance = level == this.body.level() ? this.ward.distanceTo(this.body) : Double.MAX_VALUE;
        // Far away, or not far but without a way to him, for example on the other side of a canyon
        boolean lost = distance > LEFT_BEHIND || distance > 12.0 && this.body.nemesisBrain().hunter().navigator().failures() > 3;
        this.behind = lost && NemesisConfig.GUARDS_CATCH_UP.get() ? this.behind + UPDATE_TICKS : 0;
        if (this.behind < 100 || !this.ward.onGround() && !this.ward.isInWater()) {
            return false;
        }
        this.behind = 0;
        Vec3 spot = Spots.footing(level, Rivals.placeNear(level, this.ward.blockPosition(), this.body.getRandom(), 7));
        this.body.nemesisBrain().hunter().navigator().stop();
        this.body.teleportTo(level, spot.x, spot.y, spot.z, this.body.getYRot(), 0.0F);
        return true;
    }

    // ------------------------------------------------------------------ Treasures

    private boolean reaches(Treasure treasure) {
        Vec3 center = Vec3.atCenterOf(treasure.home().pos());
        double dx = center.x - this.body.getX();
        double dz = center.z - this.body.getZ();
        double dy = center.y - this.body.getY() - 0.9;
        return treasure.home().dimension() == this.body.level().dimension() && dx * dx + dz * dz < Treasures.REACH * Treasures.REACH && Math.abs(dy) < 3.0;
    }

    /** His part of what the {@link Captain} has planned for the team. */
    private void treasures(@Nullable LivingEntity old) {
        Captain.Task task = this.squads().captain().taskOf(this.body);
        if (task == null) {
            this.goHome(Hunter.Activity.WAITING);
            return;
        }
        Treasures all = this.squads().treasures();
        this.treasure = task.treasure();
        this.role = task.role();
        ServerLevel level = all.level(this.treasure);
        Vec3 center = all.position(this.treasure);
        if (level == null || center == null) {
            return;
        }
        switch (task.role()) {
            case DEFEND -> this.defend(task, level, center, old);
            case ATTACK -> this.assault(task, level, center, old);
            case CARRY -> this.carry(all, level, old);
            case ESCORT -> this.escort(task, level, old);
            case INTERCEPT -> this.intercept(all, level);
            case RECOVER, FETCH -> this.fetch(task, level, center, old);
        }
    }

    /** Keeps everybody else away from it, and walks around it while nobody comes. */
    private void defend(Captain.Task task, ServerLevel level, Vec3 center, @Nullable LivingEntity old) {
        BlockPos middle = BlockPos.containing(center);
        if (this.treasure.state() == Treasure.State.CARRIED) {
            // Others are after the thief, so he waits where it belongs
            level = this.body.server.getLevel(this.treasure.home().dimension());
            middle = this.treasure.home().pos();
            center = Vec3.atCenterOf(middle);
            if (level == null) {
                return;
            }
        }
        boolean keeper = task.of() > 1 && this.closestTo(center, level, this.squads().captain().with(task)) == this.body;
        this.prey = this.closest(old, this.around(center, level, keeper ? KEEPER : INTRUDER, old), CHASE);
        List<BlockPos> ring = this.squads().captain().ring(this.treasure.id(), level, middle, 2.0, 6.5, 8);
        boolean hurry = this.body.distanceToSqr(center) > 100.0;
        if (ring.isEmpty()) {
            this.post = new Post(level, middle, 4.0, hurry, Hunter.Activity.PROTECTING, null);
            return;
        }
        int turn = this.body.server.getTickCount() / PATROL_TICKS;
        BlockPos spot = ring.get((task.index() * ring.size() / task.of() + turn) % ring.size());
        LivingEntity stranger = this.around(center, level, CHASE + 10.0, null).stream().min(Comparator.comparingDouble(this.body::distanceToSqr)).orElse(null);
        this.post = new Post(level, spot, 1.2, hurry, Hunter.Activity.PROTECTING, stranger != null ? stranger.getEyePosition() : outwards(center, spot));
    }

    /** They go there together, get rid of the guards, and the one who is closest takes it. */
    private void assault(Captain.Task task, ServerLevel level, Vec3 center, @Nullable LivingEntity old) {
        List<NemesisPlayer> team = this.squads().captain().with(task);
        double away = this.body.level() == level ? Math.sqrt(this.body.distanceToSqr(center)) : 1.0E6;
        if (away > ASSAULT && this.farAhead(team, center, away)) {
            this.post = new Post(level, Hunter.cell(this.body), 3.0, false, Hunter.Activity.GATHERING, center);
            return;
        }
        if (task.way() != null && away < 1.0E5 && this.goesAround(task.way(), center, away)) {
            this.post = new Post(level, Hunter.surface(level, BlockPos.containing(task.way())), 5.0, true, Hunter.Activity.STEALING, null);
            return;
        }
        List<LivingEntity> guards = this.around(center, level, INTRUDER, old);
        boolean first = this.closestTo(center, level, team) == this.body;
        // Whoever is close and not busy with one of the others has time for him
        boolean idle = guards.stream().filter(guard -> guard.position().closerThan(center, KEEPER) || guard.distanceTo(this.body) < 6.0F)
                .anyMatch(guard -> team.stream().noneMatch(friend -> friend != this.body && friend.nemesisBrain().target() == guard && friend.distanceTo(guard) < 7.0F));
        this.takes = first || guards.isEmpty();
        this.runs = this.takes && !idle && away < ASSAULT;
        this.prey = this.runs || guards.isEmpty() ? null : this.closest(old, guards, CHASE);
        this.post = new Post(level, this.treasure.home().pos(), this.takes ? 2.0 : 4.0, true, Hunter.Activity.STEALING, center);
    }

    /** Whether he still has to go to this place at the side, because it is closer to the goal than he is and he has not been there yet. */
    private boolean goesAround(Vec3 way, Vec3 goal, double away) {
        double left = Math.sqrt(way.distanceToSqr(goal));
        return away > left + 2.0 && this.body.nemesisBrain().hunter().navigator().failures() < 3
                && way.subtract(this.body.position()).horizontalDistance() > 6.0;
    }

    /** At least half of the others who go there with him are far behind. He only waits for a while. */
    private boolean farAhead(List<NemesisPlayer> team, Vec3 goal, double away) {
        int behind = 0;
        for (NemesisPlayer friend : team) {
            boolean late = friend != this.body && friend.level() == this.body.level() && friend.distanceTo(this.body) < 50.0F
                    && Math.sqrt(friend.distanceToSqr(goal)) > away + 8.0;
            behind += late ? 1 : 0;
        }
        boolean waits = behind > 0 && behind * 2 >= team.size() - 1;
        this.waited = waits ? this.waited + UPDATE_TICKS : Math.max(0, this.waited - 1);
        return waits && this.waited < MAX_WAITING;
    }

    /** Brings it home. As long as their own one is gone this does not count, so somebody has to get it back first. */
    private void carry(Treasures all, ServerLevel level, @Nullable LivingEntity old) {
        this.runs = true;
        GlobalPos goal = all.goal(this.body, this.treasure);
        ServerLevel there = goal == null ? null : this.body.server.getLevel(goal.dimension());
        if (there == null) {
            this.post = new Post(level, this.awayFrom(this.treasure.home().pos()), 6.0, true, Hunter.Activity.CARRYING, null);
            return;
        }
        Treasure missing = all.counts(this.body) ? null : all.missing(this.body);
        if (missing != null && !this.squads().captain().othersSave(this.body) && this.getBack(all, missing)) {
            return;
        }
        if (missing != null && there == this.body.level() && goal.pos().closerToCenterThan(this.body.position(), 9.0)) {
            // Here he waits, and here he can defend himself
            this.runs = false;
            this.prey = this.closest(old, this.around(Vec3.atCenterOf(goal.pos()), there, 10.0, old), 14.0);
        }
        this.post = new Post(there, goal.pos(), 1.5, true, Hunter.Activity.CARRYING, null);
    }

    /** Nobody else is left for it, so he goes after their own one although he carries the one of the others. */
    private boolean getBack(Treasures all, Treasure missing) {
        if (missing.state() == Treasure.State.CARRIED) {
            LivingEntity thief = this.squads().find(missing.carrier());
            if (thief != null && this.body.canFight(thief)) {
                this.runs = false;
                this.prey = thief;
                return true;
            }
            return false;
        }
        ServerLevel level = all.level(missing);
        Vec3 place = all.position(missing);
        if (level == null || place == null) {
            return false;
        }
        this.post = new Post(level, BlockPos.containing(place), 0.6, true, Hunter.Activity.RETURNING, null);
        return true;
    }

    /** Runs beside the one who carries it, and fights whoever wants to stop him. */
    private void escort(Captain.Task task, ServerLevel level, @Nullable LivingEntity old) {
        LivingEntity carrier = this.squads().find(this.treasure.carrier());
        if (carrier == null) {
            return;
        }
        List<LivingEntity> threats = this.threats(carrier);
        threats.addAll(this.around(carrier.position(), level, INTRUDER, old));
        this.prey = this.closest(old, threats, LEASH);
        this.post = new Post(level, Hunter.ground(carrier), 3.0 + task.index(), true, Hunter.Activity.ESCORTING, null);
    }

    /** Somebody runs away with it. He does not run after him, but to where he will be. */
    private void intercept(Treasures all, ServerLevel level) {
        LivingEntity thief = this.squads().find(this.treasure.carrier());
        if (thief == null || !this.body.canFight(thief)) {
            return;
        }
        GlobalPos goal = all.goal(thief, this.treasure);
        boolean far = this.body.level() == level && this.body.distanceTo(thief) > 12.0F && goal != null && goal.dimension() == level.dimension();
        Vec3 spot = far ? this.cutOff(thief, Vec3.atBottomCenterOf(goal.pos())) : null;
        if (spot == null) {
            this.prey = thief;
            return;
        }
        this.post = new Post(level, Hunter.surface(level, BlockPos.containing(spot)), 2.5, true, Hunter.Activity.INTERCEPTING, thief.getEyePosition());
    }

    /** The first place on the way of a runner where he can be before him. Null if he would always come too late. */
    @Nullable
    private Vec3 cutOff(LivingEntity runner, Vec3 end) {
        Vec3 way = end.subtract(runner.position());
        double length = way.horizontalDistance();
        for (int i = 1; i <= 16; i++) {
            Vec3 spot = runner.position().add(way.scale(i / 16.0));
            if (spot.subtract(this.body.position()).horizontalDistance() < length * i / 16.0) {
                return spot;
            }
        }
        return null;
    }

    /** It lies on the ground. The one who is closest gets it, the others keep everybody else away from it. */
    private void fetch(Captain.Task task, ServerLevel level, Vec3 center, @Nullable LivingEntity old) {
        Hunter.Activity activity = task.role() == Captain.Role.RECOVER ? Hunter.Activity.RETURNING : Hunter.Activity.COLLECTING;
        if (this.closestTo(center, level, this.squads().captain().with(task)) == this.body) {
            this.runs = true;
            this.post = new Post(level, BlockPos.containing(center), 0.6, true, activity, null);
        } else {
            this.prey = this.closest(old, this.around(center, level, INTRUDER, old), CHASE);
            this.post = new Post(level, BlockPos.containing(center), 4.0, true, activity, null);
        }
    }

    @Nullable
    private NemesisPlayer closestTo(Vec3 center, ServerLevel level, List<NemesisPlayer> team) {
        return team.stream().filter(other -> other.level() == level && other.isAlive())
                .min(Comparator.comparingDouble(other -> other.position().distanceToSqr(center) * (other == this.body ? 1.0 : 1.05))).orElse(null);
    }

    /** Everybody near this place who does not belong there. Whom he is after already, he follows a little further. */
    private List<LivingEntity> around(Vec3 center, ServerLevel level, double radius, @Nullable LivingEntity old) {
        List<LivingEntity> found = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (player.position().closerThan(center, player == old ? Math.min(CHASE, radius * 1.8) : radius) && this.body.canFight(player)) {
                found.add(player);
            }
        }
        return found;
    }

    /** Straight on, as far away as he needs to be. */
    private BlockPos awayFrom(BlockPos place) {
        Vec3 way = this.body.position().subtract(Vec3.atCenterOf(place)).multiply(1.0, 0.0, 1.0);
        if (way.lengthSqr() < 1.0) {
            double yaw = Math.toRadians(this.body.getYRot());
            way = new Vec3(-Math.sin(yaw), 0.0, Math.cos(yaw));
        }
        // Far enough that it counts also if he stops a little earlier
        Vec3 goal = Vec3.atCenterOf(place).add(way.normalize().scale(NemesisConfig.TREASURE_DISTANCE.get() + 14.0));
        return Hunter.surface(this.body.level(), BlockPos.containing(goal.x, this.body.getY(), goal.z));
    }

    // ------------------------------------------------------------------ Surviving

    private void survive(@Nullable LivingEntity old) {
        this.survivor.update();
        if (this.survivor.brave() || this.survivor.cornered()) {
            this.prey = this.closest(old, this.survivor.attackers(), 14.0);
        }
        BlockPos refuge = this.survivor.refuge();
        Shelter shelter = this.survivor.shelter();
        if (shelter != null) {
            this.runs = true;
            this.post = new Post(this.body.serverLevel(), shelter.goal(), 0.5, true, Hunter.Activity.HIDING, null);
        } else if (refuge != null) {
            this.runs = !this.survivor.brave();
            this.post = new Post(this.body.serverLevel(), refuge, 2.0, true, Hunter.Activity.FLEEING, null);
            if (this.order.place() == null) {
                // He does not go back to where it was dangerous
                this.home = GlobalPos.of(this.body.level().dimension(), Hunter.cell(this.body));
            }
        } else if (this.prey == null && this.survivor.watches() != null) {
            this.post = new Post(this.body.serverLevel(), Hunter.cell(this.body), 2.0, false, Hunter.Activity.SURVIVING, this.survivor.watches().add(0.0, 12.0, 0.0));
        } else if (this.prey == null) {
            LivingEntity friend = this.friends.stream().min(Comparator.comparingDouble(this.body::distanceToSqr)).orElse(null);
            // Together they are stronger
            this.post = friend != null && friend.distanceTo(this.body) > 9.0F
                    ? new Post(this.body.serverLevel(), Hunter.ground(friend), 4.0, false, Hunter.Activity.SURVIVING, null) : null;
        }
    }

    // ------------------------------------------------------------------ Friend or foe

    /** Somebody has attacked him or one of his friends. */
    public void grudge(LivingEntity attacker) {
        if (attacker != this.body && !this.squads().friends(this.body, attacker)) {
            this.grudges.put(attacker.getUUID(), this.body.tickCount + GRUDGE_TICKS);
        }
    }

    public boolean hasGrudge(LivingEntity other) {
        return this.grudges.containsKey(other.getUUID());
    }

    public void forgive() {
        this.grudges.clear();
    }

    /** Whether he fights this one if he meets him. Whether he can hurt him has been checked already. */
    public boolean enemy(LivingEntity other) {
        if (other == this.prey || this.hasGrudge(other)) {
            return true;
        }
        if (other instanceof Mob mob) {
            LivingEntity target = mob.getTarget();
            return target != null && (target == this.body || target == this.ward || this.friends.contains(target));
        }
        if (!(other instanceof ServerPlayer player)) {
            return false;
        }
        return switch (this.order.duty()) {
            case HUNT -> this.order.target() == null && this.huntable(player);
            case BATTLE -> this.combatant(player);
            case GUARD -> this.ward != null && player instanceof NemesisPlayer nemesis && (nemesis.nemesisBrain().prey() == this.ward || nemesis.nemesisBrain().target() == this.ward);
            // The other side is an enemy wherever they meet. Everybody else only if he comes too close.
            case PROTECT, STEAL, TREASURES -> this.squads().opposes(this.body, player) || this.nearTreasure(player)
                    || this.treasure != null && player.getUUID().equals(this.treasure.carrier())
                    || player instanceof NemesisPlayer nemesis && this.friends.contains(nemesis.nemesisBrain().target());
            case ATTACK, SURVIVE, REST -> false;
        };
    }

    private boolean nearTreasure(ServerPlayer player) {
        Vec3 center = this.treasure == null ? null : this.squads().treasures().position(this.treasure);
        return center != null && player.position().distanceToSqr(center) < INTRUDER * INTRUDER;
    }

    /** What counts more than being close: his actual goal. */
    public double importance(LivingEntity other) {
        if (this.treasure != null && other.getUUID().equals(this.treasure.carrier())) {
            return 6.0;
        }
        if (other == this.prey) {
            return 2.0;
        }
        return this.ward != null && this.ward.getLastHurtByMob() == other ? 2.0 : 0.0;
    }

    /** How far he may go away to pick something up or to look for food. */
    public boolean mayWander() {
        return !this.runs && this.order.duty() != Duty.GUARD && this.rival.route() == null && (this.role == null || this.role == Captain.Role.ATTACK);
    }
}

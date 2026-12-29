package com.projectnemesis.squad;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.hunt.Hunter;
import com.projectnemesis.hunt.Shelter;
import com.projectnemesis.hunt.Survivor;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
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
    private static final double INTRUDER = 13.0;
    /** But nobody is chased further than this from it. */
    private static final double CHASE = 30.0;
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
    @Nullable
    private Post post;
    private boolean runs;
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

    /** He has something better to do than to fight, for example to bring a treasure home. */
    public boolean runs() {
        return this.runs;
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
        if (this.order.duty() == Duty.STEAL && this.treasure != null && this.treasure.state() == Treasure.State.HOME && this.reaches(this.treasure)) {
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
        this.post = null;
        this.runs = false;
        this.friends = this.findFriends();
        if (this.order.duty() != Duty.SURVIVE) {
            this.survivor.stop();
        }
        switch (this.order.duty()) {
            case HUNT -> this.hunt(old);
            case BATTLE -> this.battle(old);
            case ATTACK -> this.attack();
            case GUARD -> this.guard(old);
            case PROTECT -> this.protect(old);
            case STEAL -> this.steal(old);
            case SURVIVE -> this.survive(old);
            case REST -> { }
        }
        if (this.prey == null && !this.runs) {
            this.prey = this.closest(old, this.grudges.keySet().stream().map(this.squads()::find).toList(), LEASH);
        }
        if (this.prey != null && this.order.place() == null) {
            // Wherever he ends up, that is where he stays afterwards
            this.home = GlobalPos.of(this.body.level().dimension(), Hunter.cell(this.body));
        }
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
        // Everybody has his own place around him
        List<NemesisPlayer> guards = this.colleagues();
        int index = Math.max(0, guards.indexOf(this.body));
        double angle = Math.PI * 2.0 * index / Math.max(1, guards.size()) + 0.6;
        double away = guards.size() > 4 ? 4.5 : 3.2;
        BlockPos ground = Hunter.ground(this.ward);
        BlockPos slot = ground.offset(Mth.floor(Math.cos(angle) * away + 0.5), 0, Mth.floor(Math.sin(angle) * away + 0.5));
        double distance = this.body.level() == level ? this.body.distanceTo(this.ward) : 1.0E6;
        boolean still = this.ward.getDeltaMovement().horizontalDistanceSqr() < 0.003;
        this.post = distance < 6.0 && still ? new Post(level, Hunter.cell(this.body), 2.0, false, Hunter.Activity.GUARDING, null)
                : new Post(level, distance > 10.0 ? ground : slot, distance > 10.0 ? 4.0 : 1.4, distance > 5.0, Hunter.Activity.GUARDING, null);
        this.home = GlobalPos.of(level.dimension(), ground);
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
        BlockPos spot = Rivals.placeNear(level, this.ward.blockPosition(), this.body.getRandom(), 7);
        this.body.nemesisBrain().hunter().navigator().stop();
        this.body.teleportTo(level, spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, this.body.getYRot(), 0.0F);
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

    private void protect(@Nullable LivingEntity old) {
        Treasures all = this.squads().treasures();
        this.treasure = this.order.target() != null ? all.byId(this.order.target()) : all.nearest(this.body, treasure -> true);
        ServerLevel level = this.treasure == null ? null : all.level(this.treasure);
        if (level == null || all.position(this.treasure) == null) {
            return;
        }
        List<NemesisPlayer> guards = this.colleagues();
        int index = Math.max(0, guards.indexOf(this.body));
        Vec3 center = all.position(this.treasure);
        switch (this.treasure.state()) {
            case HOME -> {
                this.prey = this.closest(old, this.around(center, level), CHASE);
                double angle = Math.PI * 2.0 * index / Math.max(1, guards.size()) + 0.4;
                double away = 3.0 + index % 2 * 1.5;
                BlockPos slot = BlockPos.containing(center.x + Math.cos(angle) * away, center.y, center.z + Math.sin(angle) * away);
                Vec3 outwards = center.add(Math.cos(angle) * 20.0, 1.0, Math.sin(angle) * 20.0);
                this.post = new Post(level, slot, 2.0, this.body.distanceToSqr(center) > 100.0, Hunter.Activity.PROTECTING, outwards);
            }
            case CARRIED -> {
                LivingEntity carrier = this.squads().find(this.treasure.carrier());
                if (carrier != null && this.body.canFight(carrier)) {
                    this.prey = carrier;
                }
            }
            case DROPPED -> this.fetch(level, center, guards, old);
        }
    }

    /** The one who is closest picks it up, the others keep everybody else away from it. */
    private void fetch(ServerLevel level, Vec3 center, List<NemesisPlayer> team, @Nullable LivingEntity old) {
        NemesisPlayer first = this.closestTo(center, level, team);
        if (first == this.body) {
            this.runs = true;
            this.post = new Post(level, BlockPos.containing(center), 0.6, true, Hunter.Activity.COLLECTING, null);
        } else {
            this.prey = this.closest(old, this.around(center, level), CHASE);
            this.post = new Post(level, BlockPos.containing(center), 5.0, true, this.order.duty() == Duty.PROTECT ? Hunter.Activity.PROTECTING : Hunter.Activity.STEALING, null);
        }
    }

    @Nullable
    private NemesisPlayer closestTo(Vec3 center, ServerLevel level, List<NemesisPlayer> team) {
        return team.stream().filter(other -> other.level() == level && other.isAlive())
                .min(Comparator.comparingDouble(other -> other.position().distanceToSqr(center) * (other == this.body ? 1.0 : 1.05))).orElse(null);
    }

    /** Everybody near a treasure who does not belong there. */
    private List<LivingEntity> around(Vec3 center, ServerLevel level) {
        List<LivingEntity> found = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (player.position().distanceToSqr(center) < INTRUDER * INTRUDER && this.body.canFight(player)) {
                found.add(player);
            }
        }
        return found;
    }

    private void steal(@Nullable LivingEntity old) {
        Treasures all = this.squads().treasures();
        this.treasure = this.order.target() != null ? all.byId(this.order.target())
                : all.nearest(this.body, treasure -> treasure.squad() == 0 || treasure.squad() != this.rival.squad());
        ServerLevel level = this.treasure == null ? null : all.level(this.treasure);
        if (level == null || all.position(this.treasure) == null) {
            return;
        }
        Vec3 center = all.position(this.treasure);
        List<NemesisPlayer> team = this.colleagues();
        switch (this.treasure.state()) {
            case HOME -> {
                if (this.rival.squad() != 0 && this.treasure.squad() == this.rival.squad()) {
                    // It is his already
                    this.post = new Post(level, this.treasure.home().pos(), 5.0, false, Hunter.Activity.PROTECTING, null);
                    this.prey = this.closest(old, this.around(center, level), CHASE);
                    return;
                }
                List<LivingEntity> guards = this.around(center, level);
                boolean first = this.closestTo(center, level, team) == this.body;
                // Alone he has to get rid of the guards first. In a team one of them goes for the treasure.
                this.runs = first && (guards.isEmpty() || team.size() > 1);
                this.prey = this.runs ? null : this.closest(old, guards, CHASE);
                this.post = new Post(level, this.treasure.home().pos(), first ? 2.0 : 4.0, true, Hunter.Activity.STEALING, center);
            }
            case CARRIED -> this.escort(all, old);
            case DROPPED -> this.fetch(level, center, team, old);
        }
    }

    private void escort(Treasures all, @Nullable LivingEntity old) {
        LivingEntity carrier = this.squads().find(this.treasure.carrier());
        if (carrier == null) {
            return;
        }
        ServerLevel level = (ServerLevel) carrier.level();
        if (carrier == this.body) {
            this.runs = true;
            GlobalPos goal = all.goal(this.body, this.treasure);
            ServerLevel there = goal == null ? null : this.body.server.getLevel(goal.dimension());
            this.post = there != null ? new Post(there, goal.pos(), 1.5, true, Hunter.Activity.CARRYING, null)
                    : new Post(level, this.awayFrom(this.treasure.home().pos()), 6.0, true, Hunter.Activity.CARRYING, null);
        } else if (this.squads().friends(this.body, carrier)) {
            this.prey = this.closest(old, this.threats(carrier), LEASH);
            this.post = new Post(level, Hunter.ground(carrier), 3.5, true, Hunter.Activity.CARRYING, null);
        } else if (this.body.canFight(carrier)) {
            this.prey = carrier;
        }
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
            case PROTECT -> this.nearTreasure(player) || this.treasure != null && player.getUUID().equals(this.treasure.carrier());
            case STEAL -> this.nearTreasure(player) || player instanceof NemesisPlayer nemesis && this.friends.contains(nemesis.nemesisBrain().target());
            case ATTACK, SURVIVE, REST -> false;
        };
    }

    private boolean nearTreasure(ServerPlayer player) {
        Vec3 center = this.treasure == null ? null : this.squads().treasures().position(this.treasure);
        return center != null && player.position().distanceToSqr(center) < INTRUDER * INTRUDER;
    }

    /** What counts more than being close: his actual goal. */
    public double importance(LivingEntity other) {
        if (other == this.prey) {
            return this.treasure != null && other.getUUID().equals(this.treasure.carrier()) ? 6.0 : 2.0;
        }
        return this.ward != null && this.ward.getLastHurtByMob() == other ? 2.0 : 0.0;
    }

    /** How far he may go away to pick something up or to look for food. */
    public boolean mayWander() {
        return !this.runs && this.order.duty() != Duty.GUARD && this.order.duty() != Duty.PROTECT;
    }
}

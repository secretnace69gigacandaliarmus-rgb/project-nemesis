package com.projectnemesis.squad;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.hunt.Hunter;
import com.projectnemesis.hunt.Spots;
import com.projectnemesis.rival.Rival;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.ToDoubleFunction;

/**
 * Thinks for a whole team as soon as treasures are involved. Twice per second it looks at where the treasures are and who is
 * alive, and tells everybody what matters most now: watch over their own one, get the one of the others, stop a thief, or bring
 * something home. Without it everybody would do the same thing at the same time.
 */
public final class Captain {
    private static final int THINK_TICKS = 10;
    /** So many of a team stay with their own treasure, if everybody may do both. */
    private static final double HOME_SHARE = 0.4;
    /** Enemies this close to a treasure mean trouble, so more of them stay at home. */
    private static final double ALARM = 30.0;
    /** A known ring of places is good for this long, unless the center moves. */
    private static final int RING_LASTS = 200;
    private static final int RING_AGAIN = 10;
    /** If nobody gets hold of a treasure for this long, they begin to risk more. */
    private static final int PATIENCE = 20 * 45;
    /** So long a team attacks from the same side. */
    private static final int LANE_LASTS = 20 * 40;

    public enum Role {
        /** Stays with their own treasure and sends everybody else away. */
        DEFEND,
        /** Goes for the treasure of the others. */
        ATTACK,
        /** Has one in his hands. */
        CARRY,
        /** Runs beside a friend who carries one. */
        ESCORT,
        /** Somebody has their own one, and he stops him. */
        INTERCEPT,
        /** Their own one lies on the ground, and he touches it. */
        RECOVER,
        /** One of the others lies on the ground, and he picks it up. */
        FETCH
    }

    /**
     * What one of them has to do.
     *
     * @param index his number among those with the same task
     * @param of    how many of them there are
     * @param way   for an attack from the side: a place they go to first, otherwise null
     */
    public record Task(Role role, Treasure treasure, int index, int of, @Nullable Vec3 way) {
    }

    /** From which side a team attacks at the moment: -1 and 1 are the sides, 0 is straight ahead. */
    private record Lane(int side, int until) {
    }

    /** Places around something, see {@link Spots#ring}. */
    private record Ring(ServerLevel level, BlockPos center, int count, int time, List<BlockPos> spots) {
    }

    private final Squads squads;
    private Map<UUID, Task> tasks = Map.of();
    private int thoughtAt = -1000;
    /** When somebody has last had a treasure in his hands. */
    private int lastTheft;
    private int askedAt = -1000;
    private final Map<UUID, Ring> rings = new HashMap<>();
    private final Map<Integer, Lane> lanes = new HashMap<>();

    Captain(Squads squads) {
        this.squads = squads;
    }

    /** @return null if there is nothing to do for him */
    @Nullable
    public Task taskOf(NemesisPlayer body) {
        int now = this.squads.server().getTickCount();
        if (Math.abs(now - this.askedAt) > 60) {
            // A new game, or new orders
            this.lastTheft = now;
        }
        this.askedAt = now;
        if (Math.abs(now - this.thoughtAt) >= THINK_TICKS) {
            this.thoughtAt = now;
            this.think();
        }
        return this.tasks.get(body.getUUID());
    }

    /** Something has happened that changes everything, for example a treasure is gone. */
    void hurry() {
        this.thoughtAt = -1000;
    }

    /** Everybody who has the same task for the same treasure. */
    public List<NemesisPlayer> with(Task task) {
        return this.squads.rivals().bodies().stream().filter(body -> {
            Task theirs = this.tasks.get(body.getUUID());
            return theirs != null && theirs.role() == task.role() && theirs.treasure() == task.treasure() && body.isAlive();
        }).toList();
    }

    /** Whether somebody else of his team already takes care of their own treasure, wherever it is. */
    public boolean othersSave(NemesisPlayer member) {
        return this.squads.rivals().bodies().stream().anyMatch(body -> {
            Task task = this.tasks.get(body.getUUID());
            return body != member && task != null && (task.role() == Role.INTERCEPT || task.role() == Role.RECOVER)
                    && body.rival().squad() == member.rival().squad() && body.isAlive();
        });
    }

    /**
     * Places where several can stand around something, everybody in a different direction and nobody in a wall.
     *
     * @param about whom or what it is about, so it has to be worked out only once for all of them
     */
    public List<BlockPos> ring(UUID about, ServerLevel level, BlockPos center, double inner, double outer, int count) {
        int now = this.squads.server().getTickCount();
        Ring known = this.rings.get(about);
        boolean same = known != null && known.level == level && known.count == count;
        if (same && now - known.time < (known.center.equals(center) ? RING_LASTS : RING_AGAIN)) {
            return known.spots;
        }
        if (this.rings.size() > 64) {
            this.rings.clear();
        }
        List<BlockPos> spots = Spots.ring(level, center, inner, outer, count);
        if (spots.isEmpty()) {
            // It is on top of a pole, under water or in a hole where nobody has room, so they wait at the surface
            spots = Spots.ring(level, Hunter.surface(level, center.offset(2, 0, 0)), inner, outer, count);
        }
        this.rings.put(about, new Ring(level, center.immutable(), count, now, spots));
        return spots;
    }

    private void think() {
        Map<Integer, List<NemesisPlayer>> sides = new LinkedHashMap<>();
        for (NemesisPlayer body : this.squads.rivals().bodies()) {
            Duty duty = this.duty(body);
            if (body.isAlive() && this.squads.awake(body.rival()) && duty.aboutTreasure()) {
                // Without teams, those who watch over something and those who want it are two sides
                int side = body.rival().squad() != 0 ? body.rival().squad() : duty == Duty.PROTECT ? -1 : 0;
                sides.computeIfAbsent(side, key -> new ArrayList<>()).add(body);
            }
        }
        if (this.squads.treasures().all().stream().anyMatch(treasure -> treasure.state() != Treasure.State.HOME)) {
            this.lastTheft = this.squads.server().getTickCount();
        }
        Map<UUID, Task> next = new HashMap<>();
        sides.forEach((side, members) -> new Plan(Math.max(0, side), members, next).make());
        this.tasks = next;
    }

    /** The longer nothing happens, the more they risk: from 0 to 1, then nobody stays at home anymore. */
    private double boldness() {
        return Mth.clamp((this.squads.server().getTickCount() - this.lastTheft - PATIENCE) / (2.0 * PATIENCE), 0.0, 1.0);
    }

    private Duty duty(NemesisPlayer body) {
        return this.squads.orderOf(body.rival()).duty();
    }

    /** One side and what it has to do. */
    private final class Plan {
        private final int squad;
        private final List<NemesisPlayer> members;
        /** Those without a task so far. */
        private final List<NemesisPlayer> free;
        private final Map<UUID, Task> next;
        private final Treasures treasures = Captain.this.squads.treasures();

        private Plan(int squad, List<NemesisPlayer> members, Map<UUID, Task> next) {
            this.squad = squad;
            this.members = members;
            this.free = new ArrayList<>(members);
            this.next = next;
        }

        private void make() {
            List<Treasure> all = this.treasures.all();
            List<Treasure> ours = all.stream().filter(this::isOurs).toList();
            List<Treasure> theirs = all.stream().filter(treasure -> !this.isOurs(treasure) && this.members.stream().anyMatch(member -> this.wants(member, treasure))).toList();
            for (Treasure treasure : all) {
                this.free.stream().filter(member -> member.getUUID().equals(treasure.carrier())).toList().forEach(member -> this.give(Role.CARRY, treasure, List.of(member)));
            }
            ours.forEach(this::save);
            theirs.forEach(this::follow);
            this.share(ours, theirs);
        }

        private boolean isOurs(Treasure treasure) {
            return this.members.stream().anyMatch(member -> this.treasures.protects(member, treasure));
        }

        private boolean wants(NemesisPlayer member, Treasure treasure) {
            Order order = Captain.this.squads.orderOf(member.rival());
            return order.duty() != Duty.PROTECT && (order.target() == null || order.isAbout(treasure.id()));
        }

        /** Together with those who have got the same task already. */
        private void give(Role role, Treasure treasure, List<NemesisPlayer> who) {
            List<NemesisPlayer> sorted = this.members.stream().filter(member -> {
                Task has = this.next.get(member.getUUID());
                return who.contains(member) || has != null && has.role() == role && has.treasure() == treasure;
            }).sorted(Comparator.comparing(NemesisPlayer::getUUID)).toList();
            Vec3 way = role == Role.ATTACK ? this.way(treasure) : null;
            for (int i = 0; i < sorted.size(); i++) {
                this.next.put(sorted.get(i).getUUID(), new Task(role, treasure, i, sorted.size(), way));
            }
            this.free.removeAll(sorted);
        }

        /** The best ones for something. Whoever does it already keeps doing it, unless somebody else is much better. */
        private List<NemesisPlayer> best(List<NemesisPlayer> from, int count, Role role, Treasure treasure, ToDoubleFunction<NemesisPlayer> cost) {
            return from.stream().sorted(Comparator.comparingDouble(member -> {
                Task before = Captain.this.tasks.get(member.getUUID());
                boolean same = before != null && before.role() == role && before.treasure() == treasure;
                return cost.applyAsDouble(member) * (same ? 0.65 : 1.0) - (same ? 3.0 : 0.0);
            })).limit(count).toList();
        }

        private boolean watched(NemesisPlayer member, Treasure treasure) {
            Task before = Captain.this.tasks.get(member.getUUID());
            return Captain.this.duty(member) == Duty.PROTECT
                    || before != null && before.treasure() == treasure && (before.role() == Role.DEFEND || before.role() == Role.INTERCEPT || before.role() == Role.RECOVER);
        }

        /** Their own treasure has been taken, or lies somewhere. */
        private void save(Treasure treasure) {
            Vec3 place = this.treasures.position(treasure);
            ServerLevel level = this.treasures.level(treasure);
            if (place == null || level == null || this.free.isEmpty()) {
                return;
            }
            if (treasure.state() == Treasure.State.DROPPED) {
                int many = this.free.size() >= 3 ? 2 : 1;
                this.give(Role.RECOVER, treasure, this.best(this.free, many, Role.RECOVER, treasure, member -> away(member, level, place)));
            } else if (treasure.state() == Treasure.State.CARRIED && !this.isOneOfUs(treasure.carrier())) {
                LivingEntity thief = Captain.this.squads.find(treasure.carrier());
                GlobalPos goal = thief == null ? null : this.treasures.goal(thief, treasure);
                // Everybody who has watched over it, and at least half of those who have nothing better to do
                int many = Math.max((int) this.free.stream().filter(member -> this.watched(member, treasure)).count(), (this.free.size() + 1) / 2);
                this.give(Role.INTERCEPT, treasure, this.best(this.free, many, Role.INTERCEPT, treasure, member -> {
                    double direct = away(member, level, place);
                    // Whoever is closer to where the thief wants to go can wait for him there
                    double ahead = goal != null && goal.dimension() == level.dimension() ? away(member, level, Vec3.atCenterOf(goal.pos())) + 4.0 : Double.MAX_VALUE;
                    return Math.min(direct, ahead) * (this.watched(member, treasure) ? 0.6 : 1.0);
                }));
            }
        }

        private boolean isOneOfUs(@Nullable UUID who) {
            Squad mine = Captain.this.squads.byId(this.squad);
            return who != null && (this.members.stream().anyMatch(member -> member.getUUID().equals(who)) || mine != null && mine.players().containsKey(who));
        }

        /** One of the others is on its way. */
        private void follow(Treasure treasure) {
            Vec3 place = this.treasures.position(treasure);
            ServerLevel level = this.treasures.level(treasure);
            List<NemesisPlayer> may = this.free.stream().filter(member -> this.wants(member, treasure)).toList();
            if (place == null || level == null || may.isEmpty() || treasure.state() == Treasure.State.HOME) {
                return;
            }
            if (treasure.state() == Treasure.State.DROPPED) {
                this.give(Role.FETCH, treasure, this.best(may, may.size() >= 3 ? 2 : 1, Role.FETCH, treasure, member -> away(member, level, place)));
            } else if (this.isOneOfUs(treasure.carrier())) {
                int many = may.size() >= 4 ? 2 : may.size() >= 2 ? 1 : 0;
                this.give(Role.ESCORT, treasure, this.best(may, many, Role.ESCORT, treasure, member -> away(member, level, place)));
            } else {
                // A third team was faster
                this.give(Role.INTERCEPT, treasure, this.best(may, Math.max(1, may.size() / 2), Role.INTERCEPT, treasure, member -> away(member, level, place)));
            }
        }

        /** Everybody else: some stay at home, the others go for a treasure. */
        private void share(List<Treasure> ours, List<Treasure> theirs) {
            if (!ours.isEmpty()) {
                this.post(ours, this.guards(ours, theirs));
            }
            this.attack(theirs, this.free);
            if (!ours.isEmpty()) {
                // There is nothing to steal for them, so they look after what they have
                this.post(ours, List.copyOf(this.free));
                return;
            }
            for (Treasure treasure : theirs) {
                // It is on its way already, so they help
                List<NemesisPlayer> may = this.free.stream().filter(member -> this.wants(member, treasure)).toList();
                if (!may.isEmpty() && treasure.state() != Treasure.State.HOME) {
                    this.give(treasure.state() == Treasure.State.DROPPED ? Role.FETCH : this.isOneOfUs(treasure.carrier()) ? Role.ESCORT : Role.INTERCEPT, treasure, may);
                }
            }
        }

        private List<NemesisPlayer> guards(List<Treasure> ours, List<Treasure> theirs) {
            List<NemesisPlayer> guards = new ArrayList<>(this.free.stream().filter(member -> Captain.this.duty(member) == Duty.PROTECT).toList());
            List<NemesisPlayer> both = this.free.stream().filter(member -> Captain.this.duty(member) == Duty.TREASURES).toList();
            List<Treasure> there = theirs.stream().filter(treasure -> treasure.state() == Treasure.State.HOME).toList();
            long total = this.members.stream().filter(member -> Captain.this.duty(member) == Duty.TREASURES).count();
            // While some of the others are dead, more of them can go
            int wanted = there.isEmpty() ? both.size() : total <= 1 ? 0 : (int) Math.round((total * HOME_SHARE * this.strengthOfOthers() + 0.1) * (1.0 - Captain.this.boldness()));
            Treasure first = ours.get(0);
            ServerLevel level = this.treasures.level(first);
            Vec3 place = this.place(first);
            if (level == null || place == null) {
                return guards;
            }
            guards.addAll(this.best(both, wanted, Role.DEFEND, first, member -> away(member, level, place)));
            // Trouble at home: whoever has not come far yet turns around
            double alarm = this.alarm(ours, theirs);
            long intruders = Math.round(ours.stream().mapToLong(treasure -> this.intruders(treasure, alarm)).sum() * (1.0 - Captain.this.boldness())) - guards.size();
            both.stream().filter(member -> !guards.contains(member) && there.stream().allMatch(target -> {
                ServerLevel where = this.treasures.level(target);
                Vec3 goal = this.treasures.position(target);
                return where == null || goal == null || away(member, where, goal) > away(member, level, place) * 1.15;
            })).sorted(Comparator.comparingDouble(member -> away(member, level, place))).limit(Math.max(0, intruders)).forEach(guards::add);
            return guards;
        }

        /** How many of those on other sides are alive at the moment, from 0 to 1. */
        private double strengthOfOthers() {
            int all = 0;
            int alive = 0;
            for (Rival other : Captain.this.squads.rivals().all()) {
                if (other.squad() != this.squad && other.squad() != 0 && other.state() != Rival.State.DISMISSED) {
                    NemesisPlayer body = Captain.this.squads.rivals().body(other);
                    all++;
                    alive += body != null && body.isAlive() ? 1 : 0;
                }
            }
            return all == 0 ? 1.0 : alive / (double) all;
        }

        /** Not always straight through the middle, where everybody expects them. */
        @Nullable
        private Vec3 way(Treasure target) {
            int now = Captain.this.squads.server().getTickCount();
            Lane lane = Captain.this.lanes.get(this.squad);
            if (lane == null || now >= lane.until || lane.until - now > LANE_LASTS * 2) {
                lane = new Lane(this.members.get(0).getRandom().nextInt(3) - 1, now + LANE_LASTS);
                Captain.this.lanes.put(this.squad, lane);
            }
            GlobalPos home = this.home();
            if (lane.side == 0 || home == null || home.dimension() != target.home().dimension()) {
                return null;
            }
            Vec3 from = Vec3.atCenterOf(home.pos());
            Vec3 way = Vec3.atCenterOf(target.home().pos()).subtract(from);
            double length = way.horizontalDistance();
            return length < 36.0 ? null : from.add(way.scale(0.5)).add(new Vec3(-way.z, 0.0, way.x).scale(lane.side * Math.min(24.0, length * 0.4) / length));
        }

        @Nullable
        private GlobalPos home() {
            Squad mine = Captain.this.squads.byId(this.squad);
            return mine == null ? null : mine.base() != null ? mine.base() : this.treasures.all().stream().filter(treasure -> treasure.squad() == this.squad)
                    .map(Treasure::home).findFirst().orElse(null);
        }

        /** In a small arena everybody is always close to everything, so there an enemy has to come closer before they turn around. */
        private double alarm(List<Treasure> ours, List<Treasure> theirs) {
            double between = Double.MAX_VALUE;
            for (Treasure mine : ours) {
                for (Treasure other : theirs) {
                    if (mine.home().dimension() == other.home().dimension()) {
                        between = Math.min(between, Math.sqrt(mine.home().pos().distSqr(other.home().pos())));
                    }
                }
            }
            return Math.min(ALARM, Math.max(8.0, between * 0.45));
        }

        private long intruders(Treasure treasure, double alarm) {
            ServerLevel level = this.treasures.level(treasure);
            Vec3 place = this.place(treasure);
            NemesisPlayer one = this.members.get(0);
            return level == null || place == null || treasure.state() == Treasure.State.CARRIED ? 0L : level.players().stream()
                    .filter(player -> player.position().closerThan(place, alarm) && one.canFight(player) && Captain.this.squads.opposes(one, player)).count();
        }

        /** Where somebody has to be who watches over it. */
        @Nullable
        private Vec3 place(Treasure treasure) {
            return treasure.state() == Treasure.State.CARRIED ? Vec3.atCenterOf(treasure.home().pos()) : this.treasures.position(treasure);
        }

        /** Everybody watches over the one his order is about, otherwise they share. */
        private void post(List<Treasure> ours, List<NemesisPlayer> guards) {
            Map<Treasure, List<NemesisPlayer>> posts = new LinkedHashMap<>();
            for (NemesisPlayer guard : guards) {
                Treasure his = Captain.this.duty(guard) != Duty.PROTECT ? null : this.treasures.byId(Captain.this.squads.orderOf(guard.rival()).target());
                if (his == null || !ours.contains(his)) {
                    his = ours.stream().min(Comparator.comparingInt(treasure -> posts.getOrDefault(treasure, List.of()).size())).get();
                }
                posts.computeIfAbsent(his, key -> new ArrayList<>()).add(guard);
            }
            posts.forEach((treasure, who) -> this.give(Role.DEFEND, treasure, who));
        }

        /** Together against one of them, and not everybody against a different one. */
        private void attack(List<Treasure> theirs, List<NemesisPlayer> who) {
            List<Treasure> there = theirs.stream().filter(treasure -> treasure.state() == Treasure.State.HOME).toList();
            List<NemesisPlayer> left = new ArrayList<>(who);
            while (!left.isEmpty() && !there.isEmpty()) {
                NemesisPlayer leader = left.get(0);
                List<Treasure> his = there.stream().filter(treasure -> this.wants(leader, treasure)).toList();
                if (his.isEmpty()) {
                    left.remove(leader);
                    continue;
                }
                Treasure target = his.stream().min(Comparator.comparingDouble(treasure -> this.way(left, treasure))).get();
                List<NemesisPlayer> going = left.stream().filter(member -> this.wants(member, target)).toList();
                this.give(Role.ATTACK, target, going);
                left.removeAll(going);
            }
        }

        /** How far it is for all of them together. They do not change their mind because of a few steps. */
        private double way(List<NemesisPlayer> group, Treasure treasure) {
            ServerLevel level = this.treasures.level(treasure);
            Vec3 place = this.treasures.position(treasure);
            if (level == null || place == null) {
                return Double.MAX_VALUE;
            }
            boolean before = group.stream().anyMatch(member -> {
                Task task = Captain.this.tasks.get(member.getUUID());
                return task != null && task.role() == Role.ATTACK && task.treasure() == treasure;
            });
            return group.stream().mapToDouble(member -> away(member, level, place)).average().orElse(0.0) * (before ? 0.7 : 1.0);
        }
    }

    private static double away(NemesisPlayer member, ServerLevel level, Vec3 place) {
        return member.level() == level ? member.position().distanceTo(place) : 1.0E5;
    }
}

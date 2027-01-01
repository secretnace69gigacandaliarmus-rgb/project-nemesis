package com.projectnemesis.brain;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.Backpack;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.fight.Choice;
import com.projectnemesis.brain.fight.FighterState;
import com.projectnemesis.brain.fight.Focus;
import com.projectnemesis.brain.fight.Gun;
import com.projectnemesis.brain.fight.Hand;
import com.projectnemesis.brain.fight.Kit;
import com.projectnemesis.brain.fight.Move;
import com.projectnemesis.brain.fight.Rules;
import com.projectnemesis.brain.fight.Situation;
import com.projectnemesis.brain.memory.Habit;
import com.projectnemesis.brain.memory.MobProfile;
import com.projectnemesis.brain.plan.Approach;
import com.projectnemesis.brain.plan.Strategist;
import com.projectnemesis.brain.sense.StateReader;
import com.projectnemesis.brain.sense.Surveyor;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.hunt.Chase;
import com.projectnemesis.hunt.Hunter;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.squad.Captain;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.Mission;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The center of it all. Every tick it goes through the same cycle: perceive, judge, plan, act, watch the result. What it
 * learns from the results lies in {@link Learning}, which outlives this body.
 *
 * <ul>
 *   <li>{@link Mission}: what he has been told to do, and who is a friend or an enemy</li>
 *   <li>{@link Opponent}: who is around, and what each of them does</li>
 *   <li>{@link Combat}: the network that fights</li>
 *   <li>{@link Tricks}: potions, ender pearls and other special things</li>
 *   <li>{@link Hunter}: the way to his prey and everything else between two fights</li>
 *   <li>{@link Strategist}: how to begin the next fight</li>
 *   <li>{@link Dreamer}: practice in his imagination</li>
 * </ul>
 */
public final class NemesisBrain {
    private static final double WATCH_DISTANCE = 40.0;
    /** With a gun somebody far away matters already. */
    private static final double WATCH_DISTANCE_GUNS = 64.0;
    private static final double START_FIGHT = 9.0;
    private static final double END_FIGHT = 17.0;
    /** On the way to a treasure he does not turn around for everybody he sees. */
    private static final double PASS_BY = 5.5;
    /** He opens fire as soon as he would need less than this to win, in ticks. */
    private static final float QUICK_KILL = 160.0F;
    private static final int ENCOUNTER_ENDS_AFTER = 20 * 25;
    private static final int MAX_OPPONENTS = 12;

    private final NemesisPlayer body;
    private final Rival rival;
    private final Learning learning;
    private final Hunter hunter;
    private final Combat combat;
    private final Tricks tricks;
    private final Mission mission;
    private final StateReader myReader = new StateReader();
    private final FighterState me = new FighterState();
    private final Map<Integer, Opponent> opponents = new LinkedHashMap<>();
    /** Those among them he would fight right now. */
    private final List<Opponent> enemies = new ArrayList<>();

    private int now;
    @Nullable
    private LivingEntity prey;
    @Nullable
    private Opponent target;
    /** Somebody he wants to fight, but there is something in between. */
    @Nullable
    private LivingEntity detour;
    private boolean fighting;
    private int noProgress;
    private Vec3 lastSpot = Vec3.ZERO;
    private int walkInstead;
    private Approach approach = Approach.CHARGE;
    private boolean approachChosen;
    private int lastDamage = -10_000;
    private final Situation scratch = new Situation();

    public NemesisBrain(NemesisPlayer body, Rival rival) {
        this.body = body;
        this.rival = rival;
        this.learning = rival.learning(body.server);
        this.hunter = new Hunter(body, this);
        this.combat = new Combat(body, this.learning, this.me);
        this.mission = new Mission(body, rival);
        this.tricks = new Tricks(body);
    }

    public Learning learning() {
        return this.learning;
    }

    public Hunter hunter() {
        return this.hunter;
    }

    public Mission mission() {
        return this.mission;
    }

    @Nullable
    public LivingEntity prey() {
        return this.prey;
    }

    @Nullable
    public LivingEntity target() {
        return this.target == null ? null : this.target.entity;
    }

    public boolean isFighting() {
        return this.fighting;
    }

    public Approach approach() {
        return this.approach;
    }

    /** The keys he presses at the moment, for the log and the tests. */
    public String keys() {
        Choice choice = this.combat.choice();
        return this.fighting ? Move.name(choice.move) + (choice.jump == 1 ? "+jump " : " ") + Hand.name(choice.hand) : this.hunter.activity().name();
    }

    public float expectation() {
        return this.combat.expectation();
    }

    // ------------------------------------------------------------------ The cycle

    public void tick() {
        this.now = this.body.tickCount;
        this.lookAtMyself();
        this.mission.tick();
        this.perceive();
        this.judge();
        this.outwit();
        if (this.playsATrick()) {
            this.combat.rest();
        } else if (this.fighting && this.target != null) {
            this.hunter.fighting();
            if (!this.hunter.navigator().cutFree()) {
                this.hunter.navigator().stop();
                this.combat.tick(this.target, this.enemies, this.mission.friends());
                this.watchProgress();
            }
        } else {
            // Somebody he wants to fight but cannot simply run to is a goal for the path search, like his prey
            boolean detour = this.detour != null && this.detour != this.prey;
            this.hunter.tick(this.mission, detour ? this.detour : this.prey, detour ? Approach.CHARGE : this.approach, this.calm());
        }
        this.study();
        this.finishEncounters();
    }

    /** Whether he drinks or throws something right now instead of fighting or walking. */
    private boolean playsATrick() {
        boolean fights = this.fighting && this.target != null;
        LivingEntity enemy = fights ? this.target.entity : this.detour != null ? this.detour : this.mission.runs() ? null : this.prey;
        boolean gun = fights && this.me.held == FighterState.GUN;
        return this.tricks.tick(enemy, fights, !gun && !this.hunter.navigator().isWorking());
    }

    private void lookAtMyself() {
        this.myReader.read(this.body, this.me, true);
        if (this.me.held != FighterState.GUN) {
            // The gun in his backpack does not lose its bullets
            this.me.loaded = this.body.hands().backpack().loaded();
        }
        this.combat.rest();
    }

    /** Somebody has his editor open. He does nothing, but a fight that is over still gets counted. */
    public void pause() {
        this.now = this.body.tickCount;
        this.lookAtMyself();
        this.finishEncounters();
    }

    /** He is switched off. */
    public void sleep() {
        this.now = this.body.tickCount;
        this.hunter.sleep();
        if (this.target != null || !this.opponents.isEmpty()) {
            this.body.hands().stopUsing();
            this.forgetFights();
        }
    }

    /** Whatever was going on does not matter anymore, for example because a game begins. */
    public void forgetFights() {
        for (Opponent o : this.opponents.values()) {
            if (o.engaged) {
                this.end(o, 0);
            }
        }
        this.opponents.clear();
        this.enemies.clear();
        this.target = null;
        this.detour = null;
        this.prey = null;
        this.fighting = false;
        this.approachChosen = false;
        this.mission.forgive();
    }

    /** Starts from scratch after something went wrong. */
    public void recover() {
        this.opponents.clear();
        this.enemies.clear();
        this.target = null;
        this.detour = null;
        this.prey = null;
        this.fighting = false;
        this.approachChosen = false;
        this.hunter.navigator().stop();
        this.body.hands().stopUsing();
        this.body.legs().stand();
    }

    // ------------------------------------------------------------------ Perceive

    private void perceive() {
        if (this.mission.prey() != this.prey) {
            this.prey = this.mission.prey();
            this.approachChosen = false;
        }
        if (this.now % 5 == 0) {
            this.lookForOpponents();
        }
        boolean armed = this.armed();
        for (Opponent o : this.opponents.values()) {
            if (o.entity.isRemoved()) {
                continue;
            }
            boolean turn = (this.now + o.entity.getId()) % 4 == 0;
            if (turn || o == this.target && (armed || o.kit.gun.exists())) {
                // With guns a moment decides, so he looks more closely
                o.sees = o.entity.level() == this.body.level() && Surveyor.sees(this.body, o.entity);
            }
            if (turn) {
                o.direct = o.sees && this.body.distanceToSqr(o.entity) < 400.0 && new Surveyor(this.body.level()).leadsTo(this.body, o.entity);
            }
            o.read(this.now, (this.now + o.entity.getId()) % 5 == 0);
            o.remember(this.me);
            if (o.mob != null && o.sees && (this.now & 1) == 0) {
                this.measure(o);
            }
        }
    }

    private boolean armed() {
        return this.body.hands().backpack().kit().canFire(this.me.loaded);
    }

    private void lookForOpponents() {
        boolean armed = this.armed();
        double far = armed ? WATCH_DISTANCE_GUNS : WATCH_DISTANCE;
        if (this.prey != null && this.prey.isAlive() && this.prey.level() == this.body.level() && this.body.canFight(this.prey)
                && this.prey.distanceTo(this.body) < far) {
            this.notice(this.prey);
        }
        for (ServerPlayer player : this.body.serverLevel().players()) {
            if (player != this.body && player != this.prey && player.distanceTo(this.body) < far * 0.6 && this.body.canFight(player) && this.mission.enemy(player)) {
                this.notice(player);
            }
        }
        double near = armed ? 26.0 : 18.0;
        for (Mob mob : this.body.level().getEntitiesOfClass(Mob.class, this.body.getBoundingBox().inflate(near, 10.0, near),
                mob -> mob.getTarget() != null && this.mission.enemy(mob) && this.body.canFight(mob))) {
            this.notice(mob);
        }
    }

    private Opponent notice(LivingEntity entity) {
        Opponent known = this.opponents.get(entity.getId());
        if (known != null) {
            return known;
        }
        if (this.opponents.size() >= MAX_OPPONENTS) {
            // Somebody who has nothing to do with this fight makes room
            this.opponents.values().removeIf(o -> !o.engaged && o != this.target);
        }
        Opponent o = new Opponent(entity, this.learning.knowledge(), this.me, this.now, this.combat.delay());
        o.sees = entity.level() == this.body.level() && Surveyor.sees(this.body, entity);
        o.direct = o.sees && new Surveyor(this.body.level()).leadsTo(this.body, entity);
        this.opponents.put(entity.getId(), o);
        if (o.mob != null) {
            int same = 0;
            for (Opponent other : this.opponents.values()) {
                same += other.mob == o.mob ? 1 : 0;
            }
            o.mob.group = Math.max(o.mob.group, Math.min(6, same));
        }
        return o;
    }

    /** Measures how a mob moves. Hits and shots are reported by {@link #wasHurt} and {@link #sawShot}. */
    private void measure(Opponent o) {
        FighterState s = o.state;
        double speed = Math.sqrt(s.vx * s.vx + s.vz * s.vz);
        double towards = -((s.x - this.me.x) * s.vx + (s.z - this.me.z) * s.vz);
        if (speed > 0.03 && speed < 0.6 && towards > 0.0 && s.invulnerable == 0) {
            o.mob.sawSpeed(speed / o.haste());
        }
        if (o.traits.flight > 0.0F && !s.onGround) {
            o.mob.sawFlying(s.y - this.me.y);
        }
    }

    // ------------------------------------------------------------------ Judge

    private void judge() {
        Opponent best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        this.enemies.clear();
        for (Opponent o : this.opponents.values()) {
            if (!this.body.canFight(o.entity) || o.entity.level() != this.body.level() || !this.mission.enemy(o.entity)) {
                continue;
            }
            this.enemies.add(o);
            double score = this.threat(o);
            if (score > bestScore) {
                bestScore = score;
                best = o;
            }
        }
        if (this.walkInstead > 0) {
            this.walkInstead--;
        }
        boolean wants = best != null && this.shouldFight(best);
        boolean fight = wants && this.canGetAt(best);
        this.detour = wants && !fight && (best.entity == this.prey || this.now - best.lastHitOnMe < 200) ? best.entity : null;
        if (fight && (!this.fighting || this.target != best)) {
            if (!this.fighting) {
                this.combat.begin();
                this.noProgress = 0;
            }
            if (NemesisConfig.DEBUG.get() && this.target != best) {
                ProjectNemesis.LOGGER.info("{} fights {}", this.body.getGameProfile().getName(), best.key);
            }
            best.approach = this.approach;
            this.walkInstead = 0;
        }
        if (!fight && this.fighting) {
            this.body.hands().stopUsing();
        }
        this.fighting = fight;
        this.target = best;
        this.planApproach();
    }

    /** Somebody runs in circles around a tree or a house. Running after him leads nowhere. */
    private void outwit() {
        LivingEntity runner = this.mission.runs() ? null : this.prey;
        Chase chase = this.hunter.chase();
        chase.watch(runner);
        Opponent o = runner == null ? null : this.opponents.get(runner.getId());
        if (o == null || this.walkInstead > 0 || this.body.isUsingItem() || this.armed() || this.now - o.lastContact < 15 || this.body.distanceTo(runner) < 3.4F
                || !chase.circles()) {
            return;
        }
        this.walkInstead = chase.outwit(runner);
        this.fighting = false;
        if (NemesisConfig.DEBUG.get()) {
            ProjectNemesis.LOGGER.info("{} sees that {} runs in circles and tries something else for {} ticks", this.body.getGameProfile().getName(), o.key, this.walkInstead);
        }
    }

    /** How urgent it is to deal with somebody. */
    private double threat(Opponent o) {
        int friends = 0;
        for (LivingEntity friend : this.mission.friends()) {
            friends += friend instanceof NemesisPlayer nemesis && nemesis.nemesisBrain().target() == o.entity ? 1 : 0;
        }
        return Focus.score(this.body.distanceTo(o.entity), o.sees, this.now - o.lastHitOnMe < 100, Math.max(0.0F, o.traits.meleeDamage),
                o.state.health / Math.max(1.0F, o.state.maxHealth), o == this.target, friends) + this.mission.importance(o.entity);
    }

    private boolean shouldFight(Opponent o) {
        double dx = o.entity.getX() - this.body.getX();
        double dz = o.entity.getZ() - this.body.getZ();
        double flat = Math.sqrt(dx * dx + dz * dz) - (o.entity.getBbWidth() - 0.6) * 0.5;
        double up = Math.abs(o.entity.getY() - this.body.getY());
        boolean flies = o.traits.flight > 0.0F;
        if (this.walkInstead > 0 && flat > 3.0) {
            return false;
        }
        if (this.mission.runs()) {
            // He has no time for this, unless somebody stands in his way or there is no way
            boolean ahead = dx * this.me.vx + dz * this.me.vz >= 0.0 || this.hunter.navigator().failures() > 0;
            // Somebody has found his hole and stands above him
            boolean above = this.mission.survivor().shelter() != null && up < 3.6;
            if (this.mission.role() != null) {
                // Nobody gets far with a treasure while somebody is stabbing him in the back
                double far = this.fighting && o == this.target ? 6.5 : this.now - o.lastHitOnMe < 50 ? 5.0 : ahead ? 3.6 : 0.0;
                return o.sees && flat < far && up < 3.2;
            }
            return o.sees && ahead && flat < 2.3 && (up < 2.5 || above);
        }
        if (this.mission.onRoute()) {
            // Somebody has told him exactly where to go, so he only defends himself
            return o.sees && up < 3.2 && flat < (this.now - o.lastHitOnMe < 60 ? 6.0 : 2.6);
        }
        boolean armed = this.armed();
        double range = armed && o.sees ? this.gunRange(o) : 0.0;
        if (this.fighting && o == this.target) {
            return flat < Math.max(END_FIGHT, range * 1.2 + 4.0) && (up < 5.5 || flies || armed) && (o.sees || this.now - o.lastSeen < (armed ? 60 : 30));
        }
        if (!o.sees) {
            return false;
        }
        boolean hitMe = this.now - o.lastHitOnMe < 80;
        if (o.entity == this.prey) {
            boolean sneaking = this.approach == Approach.AMBUSH && !this.hunter.noticedBy(o.entity) && !hitMe;
            boolean waiting = (this.approach == Approach.SNIPE || this.approach == Approach.STALK) && !hitMe
                    && (this.hunter.activity() == Hunter.Activity.SNIPING || this.hunter.activity() == Hunter.Activity.STALKING);
            double start = sneaking ? 3.4 : waiting ? 6.0 : Math.max(START_FIGHT, range);
            return flat < start && (up < 3.2 || flies && up < 8.0 || armed && !sneaking && !waiting);
        }
        // Whoever only stands in his way is not worth it, unless it is close or shoots at him
        boolean passes = this.mission.role() == Captain.Role.ATTACK && !hitMe;
        double start = o.isPlayer() ? passes ? PASS_BY : START_FIGHT : o.traits.shotRange > 0.0F && hitMe ? 14.0 : o.traits.boss ? 12.0 : 5.0;
        return flat < Math.max(start, hitMe || o.isPlayer() ? range : Math.min(range, 14.0)) && (up < 3.2 || flies || armed);
    }

    /** From how far away it makes sense to open fire on somebody with his gun. */
    private double gunRange(Opponent o) {
        Kit kit = this.body.hands().backpack().kit();
        Gun gun = kit.gun;
        for (double distance = 48.0; distance > 10.0; distance -= 6.0) {
            float chance = gun.chance(gun.aimed, 1.2F, distance, o.state.width, o.state.height);
            if (gun.ticksToKill(chance, distance, o.kit, o.state.health + o.state.absorption) < QUICK_KILL * Math.max(1.0F, o.state.maxHealth / 40.0F)) {
                return distance;
            }
        }
        return 11.0;
    }

    /** Whether the network can do something about him from here. Walls, holes and height are a matter for the path search. */
    private boolean canGetAt(Opponent o) {
        double gap = o.entity.getBoundingBox().distanceToSqr(this.body.getEyePosition());
        boolean hits = this.now - o.lastHitOnMe < 40;
        if (this.hunter.navigator().isWorking() && !o.direct && !(hits && o.sees)) {
            // First finish the bridge or the tower he is standing on
            return false;
        }
        boolean armed = this.armed();
        if (gap < 3.2 * 3.2) {
            // Close, but there may be something in between that he can neither walk nor hit over
            return o.direct || hits || o.sees && gap < 2.9 * 2.9;
        }
        return o.direct || (o.sees || this.fighting && o == this.target && armed) && (armed || this.body.hands().backpack().kit().canShoot());
    }

    private boolean calm() {
        if (this.now - this.lastDamage < 60) {
            return false;
        }
        for (Opponent o : this.enemies) {
            if (this.body.distanceTo(o.entity) < (o.kit.gun.exists() ? 40.0 : o.isPlayer() ? 18.0 : 9.0) && (o.sees || o.isPlayer())) {
                return false;
            }
        }
        return true;
    }

    private void planApproach() {
        boolean hunts = this.prey != null && Surveyor.isRealPlayer(this.prey) && this.mission.order().duty() == Duty.HUNT;
        if (this.approachChosen || !hunts) {
            if (!hunts) {
                this.approach = Approach.CHARGE;
            }
            return;
        }
        this.approachChosen = true;
        Player player = (Player) this.prey;
        this.approach = Strategist.choose(this.learning.knowledge().player(player.getUUID(), player.getGameProfile().getName()),
                this.rival.personality(),
                option -> option != Approach.SNIPE || this.body.hands().backpack().bow() != Backpack.NONE && this.body.hands().backpack().gun() == Backpack.NONE);
        if (NemesisConfig.DEBUG.get()) {
            ProjectNemesis.LOGGER.info("{} plans to {} {}", this.body.getGameProfile().getName(), this.approach, player.getGameProfile().getName());
        }
    }

    /** Notices when he runs against something in a fight, then he looks for a way around it. */
    private void watchProgress() {
        if (this.now % 20 != 0) {
            return;
        }
        boolean stuck = this.body.position().distanceToSqr(this.lastSpot) < 0.6 && this.target != null
                // Just out of his reach
                && this.target.entity.getBoundingBox().distanceToSqr(this.body.getEyePosition()) > 2.9 * 2.9
                && (this.combat.choice().move != 0 || !this.target.direct)
                // With a gun he may stand still as long as he has something to shoot at
                && !(this.target.sees && this.armed());
        this.noProgress = stuck ? this.noProgress + 1 : 0;
        this.lastSpot = this.body.position();
        if (this.noProgress >= 2) {
            this.walkInstead = 70;
            this.noProgress = 0;
        }
    }

    // ------------------------------------------------------------------ Simple actions for the hunter

    /** Shoots at somebody who is still far away. */
    public void shootFrom(LivingEntity prey) {
        this.combat.snipe(this.notice(prey));
    }

    /** Hits an animal for its meat. */
    public void swingAt(LivingEntity animal) {
        this.hunter.navigator().stop();
        this.body.hands().hold(this.body.hands().backpack().sword());
        this.body.legs().look(animal.getBoundingBox().getCenter(), 40.0F);
        this.body.legs().press(1, 0, this.body.horizontalCollision, false, false);
        if (this.body.getAttackStrengthScale(0.5F) > 0.95F && this.body.hands().mayHit(animal, null, this.me, this.me)) {
            this.body.attack(animal);
            this.body.swing(InteractionHand.MAIN_HAND);
        }
    }

    // ------------------------------------------------------------------ Watch the result

    private void study() {
        for (Opponent o : this.opponents.values()) {
            if (o.player == null || o.entity.isRemoved() || !o.entity.isAlive()) {
                continue;
            }
            boolean inFight = this.now - o.lastContact < 200 && o.sees && this.body.distanceTo(o.entity) < 22.0;
            if (inFight) {
                o.habits.tick(o, this.me, this.now);
            }
            if (this.now % Rules.DECISION_TICKS == 0) {
                this.combat.study(o, inFight);
                if (inFight) {
                    o.habits.step(o, this.viewOf(o));
                }
            }
        }
    }

    /** The movement of a player seen from him, for the habits. */
    private Situation viewOf(Opponent o) {
        Situation s = this.scratch;
        double dx = o.state.x - this.me.x;
        double dz = o.state.z - this.me.z;
        double distance = Math.max(1.0E-3, Math.sqrt(dx * dx + dz * dz));
        double fx = dx / distance;
        double fz = dz / distance;
        s.distance = distance;
        s.up = o.state.y - this.me.y;
        s.foeForward = -(o.state.vx * fx + o.state.vz * fz);
        s.foeLeft = -(o.state.vx * fz - o.state.vz * fx);
        return s;
    }

    /**
     * Called for every damage he receives, also if a shield has stopped it.
     *
     * @param amount before armor
     * @param lost   what it really cost him
     */
    public void wasHurt(DamageSource source, float amount, boolean hurt, float lost) {
        if (hurt) {
            this.lastDamage = this.now;
            this.mission.survivor().hurtBy(source);
        } else if (this.me.using == FighterState.BLOCKING) {
            this.combat.caught();
        }
        if (!(source.getEntity() instanceof LivingEntity attacker) || attacker == this.body) {
            return;
        }
        if (attacker instanceof NemesisPlayer other && other.nemesisBrain().target() != this.body && other.nemesisBrain().prey() != this.body) {
            // He only happened to stand in the way
            return;
        }
        this.isAttacked(attacker);
        if (attacker.level() != this.body.level() || !attacker.isAlive() && !source.is(DamageTypeTags.IS_EXPLOSION)) {
            return;
        }
        Opponent o = this.notice(attacker);
        if (this.body.isDeadOrDying()) {
            // This fight is counted already, but he can still learn how hard that was
            this.opponents.remove(attacker.getId());
            if (o.mob != null) {
                this.learnFromHit(o, source, source.scalesWithDifficulty() ? scaled(amount, this.body.level().getDifficulty()) : amount);
            }
            return;
        }
        o.contact(this.now);
        float real = source.scalesWithDifficulty() ? scaled(amount, this.body.level().getDifficulty()) : amount;
        if (hurt) {
            o.taken += Math.max(0.0F, lost);
            o.hitsTaken++;
        }
        if (o.mob != null) {
            this.learnFromHit(o, source, real);
        } else if (hurt) {
            o.lastHitOnMe = this.now;
        }
    }

    /** Nobody lets his friends down. */
    private void isAttacked(LivingEntity attacker) {
        this.mission.grudge(attacker);
        for (LivingEntity friend : this.mission.friends()) {
            if (friend instanceof NemesisPlayer nemesis) {
                nemesis.nemesisBrain().mission().grudge(attacker);
            }
        }
    }

    private static float scaled(float amount, Difficulty difficulty) {
        return switch (difficulty) {
            case PEACEFUL -> 0.0F;
            case EASY -> Math.min(amount / 2.0F + 1.0F, amount);
            case NORMAL -> amount;
            case HARD -> amount * 1.5F;
        };
    }

    private void learnFromHit(Opponent o, DamageSource source, float damage) {
        MobProfile mob = o.mob;
        Entity direct = source.getDirectEntity();
        if (source.is(DamageTypeTags.IS_EXPLOSION)) {
            mob.traits.blastPower = Math.max(mob.traits.blastPower, 3.0F);
            mob.traits.blastFuse = mob.traits.blastFuse <= 0.0F ? 30.0F : mob.traits.blastFuse;
        } else if (direct instanceof Projectile) {
            mob.sawShotDamage(damage);
        } else if (direct == o.entity && o.gap(this.body) < Math.max(4.0, o.entity.getBbWidth() * 2.0) && mob.isBlow(o.entity.swinging)) {
            mob.sawHit(damage, o.reached(this.body), this.body.getDeltaMovement().horizontalDistance() > 0.55);
            mob.sawInterval(this.now - o.lastBlow);
            o.lastBlow = this.now;
            o.struck = true;
        } else {
            mob.sawArea(damage, this.body.distanceTo(o.entity), this.now - o.lastArea);
            o.lastArea = this.now;
        }
        o.lastHitOnMe = this.now;
    }

    /** Somebody near him has fired a projectile. */
    public void sawShot(LivingEntity shooter, Projectile shot) {
        Opponent o = this.opponents.get(shooter.getId());
        if (o != null && o.mob != null) {
            o.mob.sawShot(shot.getDeltaMovement().length(), this.body.distanceTo(shooter), this.now - o.lastShot);
            o.lastShot = this.now;
        }
    }

    /** He has done damage to somebody. {@code amount} is what really got through. */
    public void didDamage(LivingEntity victim, float amount) {
        if (!this.body.canFight(victim) || victim instanceof Animal) {
            return;
        }
        Opponent o = this.notice(victim);
        o.contact(this.now);
        o.dealt += Math.min(amount, victim.getHealth());
        if (o.player != null) {
            o.habits.iHit(o, this.now);
        }
    }

    /** A shield has stopped one of his hits. */
    public void wasBlocked(LivingEntity victim) {
        Opponent o = this.opponents.get(victim.getId());
        if (o == null) {
            return;
        }
        o.contact(this.now);
        if (o.player != null) {
            o.player.observe(Habit.BLOCKS_IN_TIME, true);
        }
        if (victim instanceof Player && this.me.held == FighterState.AXE) {
            o.view.shieldBroken();
        }
    }

    public void sawTotem(LivingEntity victim) {
        Opponent o = this.opponents.get(victim.getId());
        if (o != null && o.player != null) {
            o.player.observe(Habit.USES_TOTEM, true);
        }
    }

    // ------------------------------------------------------------------ The end of an encounter

    private void finishEncounters() {
        List<Integer> gone = null;
        for (Map.Entry<Integer, Opponent> entry : this.opponents.entrySet()) {
            Opponent o = entry.getValue();
            boolean dead = o.entity.isDeadOrDying();
            boolean over = dead || o.entity.isRemoved() || o.engaged && this.now - o.lastContact > ENCOUNTER_ENDS_AFTER
                    || !o.engaged && this.now - o.lastSeen > 200 && o.entity != this.prey
                    || o.engaged && !this.body.canFight(o.entity) && this.now - o.lastContact > 60
                    || o.entity.level() != this.body.level() && this.now - o.lastContact > 100;
            if (over) {
                gone = gone == null ? new ArrayList<>() : gone;
                gone.add(entry.getKey());
                if (dead && o.player != null) {
                    o.player.observe(Habit.USES_TOTEM, false);
                }
                if (o.engaged) {
                    boolean mine = dead && (o.entity.getKillCredit() == this.body || o.dealt > 0.0F && this.now - o.lastContact < 100);
                    this.end(o, mine ? 1 : 0);
                }
            }
        }
        if (gone != null) {
            for (Integer id : gone) {
                Opponent o = this.opponents.remove(id);
                if (o == this.target) {
                    this.target = null;
                    this.fighting = false;
                }
            }
        }
        if (this.now % 1200 == 600 && this.prey != null && Surveyor.isRealPlayer(this.prey)) {
            this.learning.practice(this.learning.knowledge().player(this.prey.getUUID(), ((Player) this.prey).getGameProfile().getName()));
        }
    }

    private void end(Opponent o, int result) {
        if (o.ended) {
            return;
        }
        o.ended = true;
        if (o.dealt + o.taken < 1.0F) {
            return;
        }
        if (result >= 0) {
            // After a defeat the equipment was noted before he lost it
            this.learning.remember(this.body.hands().backpack().kit());
        }
        if (o.player != null) {
            double balance = (o.dealt - o.taken) / 20.0;
            Strategist.learn(o.player, o.approach, result != 0 ? result * 0.6 + balance * 0.4 : balance * 0.5);
            this.approachChosen = false;
        }
        this.learning.fought(o, result);
        if (result > 0 && o.player != null) {
            this.rival.hasWon(o.entity.getUUID(), this.body.level().getServer());
        }
        if (NemesisConfig.DEBUG.get()) {
            ProjectNemesis.LOGGER.info("{} against {}: {}, dealt {}, taken {}", this.body.getGameProfile().getName(), o.key,
                    result > 0 ? "won" : result < 0 ? "lost" : "open", o.dealt, o.taken);
        }
    }

    /** Called while he still has everything with him. */
    public void aboutToDie() {
        this.learning.remember(this.body.hands().backpack().kit());
    }

    public void died(DamageSource source) {
        for (Opponent o : new ArrayList<>(this.opponents.values())) {
            boolean killer = source.getEntity() == o.entity || o.engaged && this.now - o.lastContact < 200;
            if (source.getEntity() == o.entity) {
                o.taken += this.body.healthBefore();
            }
            if (o.engaged) {
                this.end(o, killer ? -1 : 0);
            }
        }
        this.opponents.clear();
        this.enemies.clear();
        this.target = null;
        this.fighting = false;
        this.hunter.navigator().stop();
    }

    /** He leaves the game. */
    public void close() {
        for (Opponent o : this.opponents.values()) {
            if (o.engaged) {
                this.end(o, 0);
            }
        }
        this.opponents.clear();
        this.enemies.clear();
        this.hunter.close();
    }
}

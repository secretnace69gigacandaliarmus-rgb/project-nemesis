package com.projectnemesis.brain;

import com.projectnemesis.body.Backpack;
import com.projectnemesis.body.Hands;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.dream.Dojo;
import com.projectnemesis.brain.dream.Policy;
import com.projectnemesis.brain.fight.Aim;
import com.projectnemesis.brain.fight.Choice;
import com.projectnemesis.brain.fight.FighterState;
import com.projectnemesis.brain.fight.Focus;
import com.projectnemesis.brain.fight.Hand;
import com.projectnemesis.brain.fight.Kit;
import com.projectnemesis.brain.fight.Move;
import com.projectnemesis.brain.fight.Rules;
import com.projectnemesis.brain.fight.Senses;
import com.projectnemesis.brain.fight.ShieldArm;
import com.projectnemesis.brain.fight.Situation;
import com.projectnemesis.brain.fight.Steering;
import com.projectnemesis.brain.fight.Surroundings;
import com.projectnemesis.brain.fight.Traits;
import com.projectnemesis.brain.memory.Skill;
import com.projectnemesis.brain.net.Cortex;
import com.projectnemesis.brain.net.Region;
import com.projectnemesis.brain.sense.Surveyor;
import com.projectnemesis.config.NemesisConfig;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

import java.util.Collection;
import java.util.List;
import java.util.Random;

/**
 * Thinks and acts during a fight. Ten times per second the situation goes through the network, and in between his body
 * carries out the decision: move the crosshair, press the keys, use the hands. {@link com.projectnemesis.brain.fight.Fight}
 * does the same with imagined bodies, so both have to follow the same rules.
 */
final class Combat {
    private final NemesisPlayer body;
    private final Learning learning;
    private final FighterState me;
    private final Random random = new Random();
    private final Situation situation = new Situation();
    private final Choice choice = new Choice();
    private final Choice theirChoice = new Choice();
    private final Aim aim = new Aim();
    private final Steering steering = new Steering();
    private final Surroundings around = new Surroundings();
    private final Kit theirKit = new Kit();
    private final Traits myTraits = new Traits();
    private final ShieldArm arm = new ShieldArm();

    private final float[] view = new float[Senses.SIZE];
    private final float[] middle = new float[Cortex.WIDTH];
    private final float[] features = new float[Cortex.WIDTH];
    private final float[] hidden = new float[Region.HIDDEN];
    private final float[] out = new float[Policy.SIZE];
    private final float[] scratch = new float[Senses.SIZE];

    private int clock;
    private float expectation;

    Combat(NemesisPlayer body, Learning learning, FighterState me) {
        this.body = body;
        this.learning = learning;
        this.me = me;
    }

    Choice choice() {
        return this.choice;
    }

    /** How well he thinks the fight will go, about -1 (lost) to 2 (won easily). */
    float expectation() {
        return this.expectation;
    }

    void begin() {
        this.clock = 0;
        this.choice.set(Move.STAND, 0, Hand.NOTHING);
        this.skill();
    }

    private void skill() {
        Skill.apply(this.aim, this.learning.knowledge().experience);
    }

    /** His shield arm rests between the fights as well. */
    void rest() {
        this.arm.tick(this.me.using == FighterState.BLOCKING);
    }

    /** His shield has stopped a blow. */
    void caught() {
        this.arm.caught();
    }

    int delay() {
        return Skill.delay(this.learning.knowledge().experience);
    }

    /**
     * One tick of a fight.
     *
     * @param enemies everybody he has to deal with, the opponent as well
     * @param friends those on his side who are close enough to matter
     */
    void tick(Opponent opponent, Collection<Opponent> enemies, List<LivingEntity> friends) {
        if (this.clock++ % Rules.DECISION_TICKS == 0) {
            this.decide(opponent, enemies, friends);
        }
        this.act(opponent);
    }

    private void decide(Opponent o, Collection<Opponent> enemies, List<LivingEntity> friends) {
        Situation s = this.situation;
        Kit kit = this.body.hands().backpack().kit();
        o.view.delay = this.delay();
        o.view.look(s, this.me, kit, o.kit, o.traits, false);
        this.lookAround(o, kit);
        this.company(o, enemies, friends);
        s.around.set(this.around);
        s.courage = this.learning.courage();
        s.lastMove = this.choice.move;
        s.lastJump = this.choice.jump;
        s.lastHand = this.choice.hand;
        s.turnSpeed = this.aim.speed;
        s.jitter = this.aim.jitter;
        s.sighted = o.sighted;
        s.tired = o.entity instanceof NemesisPlayer && this.arm.tired();
        this.lookAt(o, kit);
        s.aimYaw = Rules.wrapDegrees(this.aim.yaw - this.me.yaw);
        s.aimPitch = this.aim.pitch - this.me.pitch;
        s.findOptions();

        Senses.write(s, this.view, 0);
        Instinct instinct = Instinct.get();
        instinct.cortex.forward(this.view, 0, this.middle, this.features, 0, 1);
        this.learning.region(o, hasGuns(kit, o)).forward(this.features, 0, this.hidden, 0, this.out, 0, 1);
        Policy.sample(this.out, 0, s.moves, s.jumps, s.hands, NemesisConfig.CALM.get().floatValue(), this.random, this.choice);
        this.expectation = this.out[Policy.VALUE];
    }

    private static boolean hasGuns(Kit kit, Opponent o) {
        return kit.gun.exists() || o.kit.gun.exists();
    }

    private void lookAround(Opponent o, Kit kit) {
        Surveyor surveyor = new Surveyor(this.body.level());
        FighterState foe = o.view.seen();
        double dx = foe.x - this.me.x;
        double dz = foe.z - this.me.z;
        double length = Math.max(1.0E-3, Math.sqrt(dx * dx + dz * dz));
        surveyor.look(this.body, dx / length, dz / length, this.around);
        surveyor.lookBehind(foe.x, foe.y, foe.z, dx / length, dz / length, this.around);
        this.around.sight = o.sees;
        this.around.hides = hasGuns(kit, o);
        if (this.around.hides) {
            surveyor.cover(this.body, o.entity, dx / length, dz / length, this.around);
        }
        Surveyor.projectiles(this.body, this.around);
    }

    /** Everybody else who takes part. Alone against one player it is a duel, then there is nothing to say. */
    private void company(Opponent o, Collection<Opponent> enemies, List<LivingEntity> friends) {
        Surroundings a = this.around;
        a.clearCompany();
        if (o.isPlayer() && enemies.size() <= 1 && friends.isEmpty()) {
            a.foeOnMe = true;
            a.huntedBy = 1;
            return;
        }
        for (Opponent other : enemies) {
            boolean onMe = this.goesForMe(other);
            a.huntedBy += onMe ? 1 : 0;
            a.theirHealth += Math.min(3.0F, other.state.health / 20.0F);
            if (other == o) {
                a.foeOnMe = onMe;
                continue;
            }
            double range = Math.sqrt(square(other.state.x - this.me.x) + square(other.state.z - this.me.z));
            a.enemy(other.state.x, other.state.z, range, Math.max(other.traits.meleeDamage, other.traits.shotDamage), other.traits.shotRange > 0.0F);
        }
        FighterState foe = o.view.seen();
        for (LivingEntity friend : friends) {
            double range = Math.sqrt(square(friend.getX() - this.me.x) + square(friend.getZ() - this.me.z));
            boolean same = friend instanceof NemesisPlayer nemesis ? nemesis.nemesisBrain().target() == o.entity : friend.getLastHurtMob() == o.entity;
            a.friend(friend.getX(), friend.getZ(), range, friend.getHealth() / Math.max(1.0F, friend.getMaxHealth()), same);
            a.ourHealth += friend.getHealth() / 20.0F;
            a.friendInLine |= Focus.inLine(this.me.x, this.me.z, foe.x, foe.z, friend.getX(), friend.getZ());
        }
        a.ourHealth += this.me.health / 20.0F;
    }

    private boolean goesForMe(Opponent o) {
        if (o.entity instanceof Mob mob) {
            return mob.getTarget() == this.body;
        }
        if (o.entity instanceof NemesisPlayer nemesis) {
            return nemesis.nemesisBrain().target() == this.body;
        }
        // Nobody knows what a human is up to, but whoever looks at him or has just hit him means him
        double yaw = Rules.yawTo(this.me.x - o.state.x, this.me.z - o.state.z);
        return this.body.tickCount - o.lastHitOnMe < 60 || Math.abs(Rules.wrapDegrees((float) yaw - o.state.yaw)) < 35.0F;
    }

    private static double square(double value) {
        return value * value;
    }

    /** Works out where his crosshair has to go. */
    private void lookAt(Opponent o, Kit kit) {
        int hand = this.choice.hand;
        boolean gun = kit.canFire(this.me.loaded) && this.me.held == FighterState.GUN;
        if (gun && (Hand.trigger(hand) || hand == Hand.DRAW)) {
            this.aim.gun(this.me, o.view.seen(), o.view.delay, kit.gun, !o.isPlayer());
        } else {
            this.aim.target(this.me, o.view.seen(), o.view.delay, kit, !gun && (hand == Hand.DRAW || hand == Hand.SHOOT));
        }
    }

    private void act(Opponent o) {
        LivingEntity target = o.entity;
        Hands hands = this.body.hands();
        Kit kit = hands.backpack().kit();
        int hand = this.choice.hand;
        boolean armed = kit.gun.exists();
        o.guns |= this.me.held == FighterState.GUN || o.state.held == FighterState.GUN;
        this.lookAt(o, kit);
        boolean busy = armed && (Hand.trigger(hand) || hand == Hand.DRAW || this.me.using == FighterState.RELOADING);
        this.steering.steer(this.choice.move, this.aim.yaw, this.aim.pitch, this.me.yaw, this.around, this.body.legs().canSprint() && !busy);
        this.aim.hold(this.me);
        this.aim.turn(this.me, this.steering.lookYaw, this.steering.lookPitch, this.random);
        this.body.legs().face(this.me.yaw, this.me.pitch);
        int hits = hands.hits();
        hands.fight(hand, target, o.isPlayer() ? o.view : null, this.me, o.state);
        if (hands.hits() > hits) {
            o.hitsDealt++;
        }
        if (armed && Hand.trigger(hand)) {
            this.pullTrigger(o, kit);
        }
        boolean walks = this.steering.forward != 0 || this.steering.left != 0;
        // Reflexes: up a block that is in the way, and swim instead of drowning
        boolean jump = this.choice.jump == 1 || walks && this.body.horizontalCollision && this.body.onGround() || this.body.isInWater();
        this.body.legs().steer(this.steering, jump);
    }

    /** Shoots as soon as it is worth a bullet, and never through a friend. */
    private void pullTrigger(Opponent o, Kit kit) {
        if (this.me.held != FighterState.GUN || this.me.using == FighterState.RELOADING) {
            return;
        }
        Hands hands = this.body.hands();
        if (this.me.loaded == 0) {
            hands.reload();
            return;
        }
        if (o.sighted < o.view.delay || this.around.friendInLine || !this.aim.onTarget(this.me, o.view.seen(), kit.gun)) {
            return;
        }
        int shots = hands.fire();
        for (int i = 0; i < shots; i++) {
            this.aim.kick(this.me, kit.gun.kick, this.random);
        }
        if (shots > 0) {
            this.body.legs().face(this.me.yaw, this.me.pitch);
        }
    }

    // ------------------------------------------------------------------ Shooting with a bow from a distance

    /** Stands off and shoots, moving sideways from time to time. */
    void snipe(Opponent o) {
        Backpack backpack = this.body.hands().backpack();
        Kit kit = backpack.kit();
        boolean ready = this.me.using == FighterState.DRAWING && this.me.useTicks >= kit.drawTicks;
        this.aim.target(this.me, o.view.seen(), o.view.delay, kit, true);
        float off = Math.abs(Rules.wrapDegrees(this.aim.yaw - this.me.yaw)) + Math.abs(this.aim.pitch - this.me.pitch);
        int side = (this.clock++ / 34 & 1) == 0 ? Move.LEFT : Move.RIGHT;
        this.choice.set(side, 0, ready && off < 3.0F ? Hand.SHOOT : Hand.DRAW);
        this.lookAroundOnlyGround(o);
        this.act(o);
    }

    private void lookAroundOnlyGround(Opponent o) {
        double dx = o.state.x - this.me.x;
        double dz = o.state.z - this.me.z;
        double length = Math.max(1.0E-3, Math.sqrt(dx * dx + dz * dz));
        new Surveyor(this.body.level()).look(this.body, dx / length, dz / length, this.around);
        int octant = Move.octant(this.choice.move);
        if (this.around.drop[octant] < 1.2F || this.around.clear[octant] < 0.8F) {
            this.choice.move = Move.STAND;
        }
    }

    // ------------------------------------------------------------------ Watching how the other one decides

    /**
     * Notes what a player did in which situation. From these moments he builds his copy of that player. Everything is seen
     * from the side of the player, as well as the server can know it.
     */
    void study(Opponent o, boolean worthwhile) {
        if (o.player == null) {
            return;
        }
        o.actions.read(o.own, this.me, this.theirChoice);
        if (o.real && o.theirsReady && worthwhile) {
            this.learning.memory().records(o.player.id).add(o.theirs, this.theirChoice, this.scratch);
            this.learning.memory().recorded(o.player.id);
        }
        if (!o.real) {
            return;
        }
        Situation s = o.theirs;
        this.theirKit.set(this.body.hands().backpack().kit());
        this.myTraits.describePlayer(this.theirKit, this.body.getMaxHealth());
        o.theirView.look(s, o.own, o.kit, this.theirKit, this.myTraits, true);
        FighterState mine = o.theirView.seen();
        double dx = mine.x - o.own.x;
        double dz = mine.z - o.own.z;
        double length = Math.max(1.0E-3, Math.sqrt(dx * dx + dz * dz));
        Surveyor surveyor = new Surveyor(o.entity.level());
        surveyor.look(o.entity, dx / length, dz / length, o.theirGround);
        surveyor.lookBehind(mine.x, mine.y, mine.z, dx / length, dz / length, o.theirGround);
        o.theirGround.sight = o.sees;
        o.theirGround.hides = hasGuns(this.theirKit, o);
        if (o.theirGround.hides && worthwhile) {
            surveyor.cover(o.entity, this.body, dx / length, dz / length, o.theirGround);
        }
        Surveyor.projectiles(o.entity, o.theirGround);
        o.theirGround.clearCompany();
        o.theirGround.foeOnMe = true;
        o.theirGround.huntedBy = 1;
        s.around.set(o.theirGround);
        s.sighted = o.sighted;
        Dojo.asSeen(s, this.theirChoice);
        // Where a human wants to aim is not visible, so the distance of his crosshair to the opponent has to do
        s.aimYaw = Rules.wrapDegrees(Rules.yawTo(dx, dz) - o.own.yaw);
        s.aimPitch = Rules.pitchTo(dx, mine.y + 1.4 - o.own.y - o.own.eye, dz) - o.own.pitch;
        s.findOptions();
        o.theirsReady = true;
    }
}

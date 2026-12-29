package com.projectnemesis.brain;

import com.projectnemesis.body.Backpack;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.dream.Dojo;
import com.projectnemesis.brain.dream.Policy;
import com.projectnemesis.brain.fight.Aim;
import com.projectnemesis.brain.fight.Choice;
import com.projectnemesis.brain.fight.FighterState;
import com.projectnemesis.brain.fight.Hand;
import com.projectnemesis.brain.fight.Kit;
import com.projectnemesis.brain.fight.Move;
import com.projectnemesis.brain.fight.Rules;
import com.projectnemesis.brain.fight.Senses;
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

import java.util.Collection;
import java.util.Random;

/**
 * Thinks and acts during a fight. Ten times per second the situation goes through the network, and in between his body
 * carries out the decision: move the crosshair, press the keys, use the hands.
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

    int delay() {
        return Skill.delay(this.learning.knowledge().experience);
    }

    /** One tick of a fight. */
    void tick(Opponent opponent, Collection<Opponent> everyone) {
        if (this.clock++ % Rules.DECISION_TICKS == 0) {
            this.decide(opponent, everyone);
        }
        this.act(opponent);
    }

    private void decide(Opponent o, Collection<Opponent> everyone) {
        Situation s = this.situation;
        o.view.delay = this.delay();
        o.view.look(s, this.me, this.body.hands().backpack().kit(), o.kit, o.traits, false);
        Surveyor surveyor = new Surveyor(this.body.level());
        this.lookAround(s, o, everyone, surveyor);
        s.courage = this.learning.courage();
        s.lastMove = this.choice.move;
        s.lastJump = this.choice.jump;
        s.lastHand = this.choice.hand;
        s.turnSpeed = this.aim.speed;
        s.jitter = this.aim.jitter;
        boolean shooting = this.choice.hand == Hand.DRAW || this.choice.hand == Hand.SHOOT;
        this.aim.target(this.me, o.view.seen(), o.view.delay, s.kit, shooting);
        s.aimYaw = Rules.wrapDegrees(this.aim.yaw - this.me.yaw);
        s.aimPitch = this.aim.pitch - this.me.pitch;
        s.findOptions();

        Senses.write(s, this.view, 0);
        Instinct instinct = Instinct.get();
        instinct.cortex.forward(this.view, 0, this.middle, this.features, 0, 1);
        this.learning.region(o).forward(this.features, 0, this.hidden, 0, this.out, 0, 1);
        Policy.sample(this.out, 0, s.moves, s.jumps, s.hands, NemesisConfig.CALM.get().floatValue(), this.random, this.choice);
        this.expectation = this.out[Policy.VALUE];
    }

    private void lookAround(Situation s, Opponent o, Collection<Opponent> everyone, Surveyor surveyor) {
        FighterState foe = o.view.seen();
        double dx = foe.x - this.me.x;
        double dz = foe.z - this.me.z;
        double length = Math.max(1.0E-3, Math.sqrt(dx * dx + dz * dz));
        surveyor.look(this.body, dx / length, dz / length, this.around);
        surveyor.lookBehind(foe.x, foe.y, foe.z, dx / length, dz / length, this.around);
        this.around.sight = o.sees;
        Surveyor.projectiles(this.body, this.around);
        this.around.others = 0;
        this.around.othersClose = 0;
        this.around.friends = 0;
        if (!o.isPlayer()) {
            double nearest = Double.MAX_VALUE;
            for (Opponent other : everyone) {
                if (other == o || other.isPlayer() || !other.entity.isAlive()) {
                    continue;
                }
                double range = other.entity.distanceToSqr(this.body);
                if (range > 256.0) {
                    continue;
                }
                this.around.others++;
                this.around.othersClose += range < 16.0 ? 1 : 0;
                if (range < nearest) {
                    nearest = range;
                    this.around.otherX = other.state.x;
                    this.around.otherZ = other.state.z;
                    this.around.otherDamage = Math.max(other.traits.meleeDamage, other.traits.shotDamage);
                    this.around.otherShoots = other.traits.shotRange > 0.0F;
                }
            }
        }
        s.around.set(this.around);
    }

    private void act(Opponent o) {
        LivingEntity target = o.entity;
        Backpack backpack = this.body.hands().backpack();
        boolean shooting = this.choice.hand == Hand.DRAW || this.choice.hand == Hand.SHOOT;
        this.aim.target(this.me, o.view.seen(), o.view.delay, backpack.kit(), shooting);
        this.steering.steer(this.choice.move, this.aim.yaw, this.aim.pitch, this.me.yaw, this.around, this.body.legs().canSprint());
        this.aim.turn(this.me, this.steering.lookYaw, this.steering.lookPitch, this.random);
        this.body.legs().face(this.me.yaw, this.me.pitch);
        int hits = this.body.hands().hits();
        this.body.hands().fight(this.choice.hand, target, o.isPlayer() ? o.view : null, this.me, o.state);
        if (this.body.hands().hits() > hits) {
            o.hitsDealt++;
        }
        boolean walks = this.steering.forward != 0 || this.steering.left != 0;
        // Reflexes: up a block that is in the way, and swim instead of drowning
        boolean jump = this.choice.jump == 1 || walks && this.body.horizontalCollision && this.body.onGround() || this.body.isInWater();
        this.body.legs().steer(this.steering, jump);
    }

    // ------------------------------------------------------------------ Shooting from a distance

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
        if (o.theirsReady && worthwhile) {
            o.actions.read(o.own, this.me, this.theirChoice);
            this.learning.memory().records(o.player.id).add(o.theirs, this.theirChoice, this.scratch);
            this.learning.memory().recorded(o.player.id);
        } else {
            o.actions.read(o.own, this.me, this.theirChoice);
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
        Surveyor.projectiles(o.entity, o.theirGround);
        s.around.set(o.theirGround);
        Dojo.asSeen(s, this.theirChoice);
        // Where a human wants to aim is not visible, so the distance of his crosshair to the opponent has to do
        s.aimYaw = Rules.wrapDegrees(Rules.yawTo(dx, dz) - o.own.yaw);
        s.aimPitch = Rules.pitchTo(dx, mine.y + 1.4 - o.own.y - o.own.eye, dz) - o.own.pitch;
        s.findOptions();
        o.theirsReady = true;
    }
}

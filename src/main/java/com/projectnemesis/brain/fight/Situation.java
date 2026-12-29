package com.projectnemesis.brain.fight;

/**
 * What a fighter knows when he decides. Everything about the opponent is a few ticks old, as long as the reaction time.
 * Speeds and positions are seen from the line to the opponent: forward is towards him, left is to the left of that line.
 */
public final class Situation {
    // Himself
    public final FighterState me = new FighterState();
    public final Kit kit = new Kit();
    public double myForward;
    public double myLeft;
    public double myUp;
    /** How far the crosshair is off, in degrees. */
    public float aimYaw;
    public float aimPitch;

    // The opponent
    public final FighterState foe = new FighterState();
    public final Kit foeKit = new Kit();
    public final Traits traits = new Traits();
    public double distance;
    public double up;
    /** From his own eyes to the hitbox of the opponent. */
    public double gap;
    /** The same from where the opponent sees him. */
    public double seenGap;
    /** From the opponent to his hitbox. */
    public double foeGap;
    public double foeForward;
    public double foeLeft;
    public double foeUp;
    /** 0 if the opponent looks straight at him, 180 if he looks away. */
    public float foeAngle;
    /** Estimate from what could be seen, 0 to 1. */
    public float foeRecharge = 1.0F;
    public int foeShieldLock;
    public int sinceFoeSwing;
    /** Ticks since his last shot, and an estimate of the bullets he has left. */
    public int sinceFoeShot;
    public int foeLoaded;
    /** Angle between the crosshair of the opponent and the middle of his own body, in degrees. */
    public float foeAim;
    /** For how many ticks he has seen the opponent. Without that he does not shoot. */
    public int sighted;

    public final Surroundings around = new Surroundings();
    public final HabitMeter habits = new HabitMeter();
    /** The last decision steps of the opponent, see {@link Watcher#history}. */
    public final float[] history = new float[Watcher.HISTORY * 5];

    // The way he wants to fight, and his last decision
    public float courage = 1.0F;
    public int delay;
    /** How fast he turns and how much his hand shakes, see {@link Aim}. */
    public float turnSpeed = 30.0F;
    public float jitter = 2.0F;
    public int lastMove;
    public int lastJump;
    public int lastHand;

    /** His arm needs a break from the shield, see {@link ShieldArm}. */
    public boolean tired;

    /** The options that make sense right now, one bit each. */
    public int moves = (1 << Move.COUNT) - 1;
    public int jumps = 3;
    public int hands = (1 << Hand.COUNT) - 1;

    public boolean canMove(int move) {
        return (this.moves & 1 << move) != 0;
    }

    public boolean canJump() {
        return (this.jumps & 2) != 0;
    }

    public boolean canDo(int hand) {
        return (this.hands & 1 << hand) != 0;
    }

    /** In reach in both views, so a hit would count and look fair. */
    public boolean inReach() {
        return this.gap <= Rules.REACH && this.seenGap <= Rules.REACH;
    }

    /** Works out what is possible. Called at the end, when everything else is known. */
    public void findOptions() {
        int moves = 1 << Move.STAND;
        for (int move = 1; move < Move.COVER; move++) {
            int octant = move == Move.FLEE ? Steering.escape(this.around) : Move.octant(move);
            float space = Move.sprints(move) ? 1.8F : 1.0F;
            if (this.around.drop[octant] >= space) {
                moves |= 1 << move;
            }
        }
        if (this.around.hides && this.around.cover < Surroundings.VIEW) {
            moves |= 1 << Move.COVER;
        }
        this.moves = moves;
        this.jumps = this.me.onGround || this.me.inWater ? 3 : 1;

        int hands = 1 << Hand.NOTHING | 1 << Hand.STRIKE;
        if (this.kit.hasAxe()) {
            hands |= 1 << Hand.AXE;
        }
        if (this.kit.shield && this.me.shieldLock == 0 && !this.tired) {
            hands |= 1 << Hand.SHIELD;
        }
        if (this.kit.canFire(this.me.loaded)) {
            boolean busy = this.me.using == FighterState.RELOADING;
            if (this.me.loaded > 0 && !busy) {
                hands |= 1 << Hand.DRAW | 1 << Hand.SHOOT | 1 << Hand.HIP;
            }
            if (busy || this.me.loaded < this.kit.gun.magazine && this.kit.bullets > 0) {
                hands |= 1 << Hand.RELOAD;
            }
        } else if (this.kit.canShoot()) {
            boolean ready = this.me.using == FighterState.DRAWING && this.me.useTicks >= 4;
            if (!(this.kit.keepsCharge && ready && this.me.useTicks >= this.kit.drawTicks)) {
                hands |= 1 << Hand.DRAW;
            }
            if (ready && (!this.kit.keepsCharge || this.me.useTicks >= this.kit.drawTicks)) {
                hands |= 1 << Hand.SHOOT;
            }
        }
        if (this.kit.heals > 0 && this.me.health < this.me.maxHealth - 0.5F && (!this.kit.healNeedsHunger || this.me.food < 20.0F)) {
            hands |= 1 << Hand.HEAL;
        }
        this.hands = hands;
    }
}

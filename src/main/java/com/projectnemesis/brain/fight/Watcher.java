package com.projectnemesis.brain.fight;

/**
 * Watches one opponent. It keeps the last moments of both, so the brain gets a picture that is as old as his reaction
 * time, and it estimates what cannot be seen directly, for example how far the weapon of the opponent has recharged.
 */
public final class Watcher {
    private static final int LENGTH = 16;
    public static final int HISTORY = 5;

    private final FighterState[] foes = new FighterState[LENGTH];
    private final double[] myX = new double[LENGTH];
    private final double[] myY = new double[LENGTH];
    private final double[] myZ = new double[LENGTH];
    private int count;
    private int sinceSwing = 40;
    private int lastHeld;
    private int shieldLock;
    private final int[] swingAge = new int[LENGTH];
    private final int[] lockAge = new int[LENGTH];
    private int sinceShot = 200;
    /** Shots since the opponent has reloaded. */
    private int spent;
    private int reloadTicks;

    public final HabitMeter habits = new HabitMeter();
    /** Forward, left and up speed, swing and guard of the opponent in the last decision steps, the newest first. */
    public final float[] history = new float[HISTORY * 5];
    private boolean swungSinceDecision;
    private int decisionSwingAge = 40;

    /** Reaction time in ticks. */
    public int delay = 3;

    public Watcher() {
        for (int i = 0; i < LENGTH; i++) {
            this.foes[i] = new FighterState();
        }
    }

    public void reset(FighterState me, FighterState foe) {
        this.count = 0;
        this.sinceSwing = 40;
        this.shieldLock = 0;
        this.lastHeld = foe.held;
        this.habits.reset();
        java.util.Arrays.fill(this.history, 0.0F);
        this.swungSinceDecision = false;
        this.decisionSwingAge = 40;
        this.sinceShot = 200;
        this.spent = 0;
        this.reloadTicks = 0;
        for (int i = 0; i < LENGTH; i++) {
            this.foes[i].set(foe);
            this.myX[i] = me.x;
            this.myY[i] = me.y;
            this.myZ[i] = me.z;
            this.swingAge[i] = 40;
            this.lockAge[i] = 0;
        }
    }

    /** Once per tick, after both have moved. */
    public void tick(FighterState me, FighterState foe) {
        this.count = this.count + 1 & 0x3FFFFFFF;
        int slot = this.count % LENGTH;
        this.foes[slot].set(foe);
        this.myX[slot] = me.x;
        this.myY[slot] = me.y;
        this.myZ[slot] = me.z;
        this.sinceSwing = foe.swung || foe.held != this.lastHeld ? 0 : Math.min(1000, this.sinceSwing + 1);
        this.lastHeld = foe.held;
        this.shieldLock = Math.max(0, this.shieldLock - 1);
        this.swingAge[slot] = this.sinceSwing;
        this.lockAge[slot] = this.shieldLock;
        this.sinceShot = foe.fired ? 0 : Math.min(200, this.sinceShot + 1);
        this.spent += foe.fired ? 1 : 0;
        if (foe.using == FighterState.RELOADING) {
            this.reloadTicks++;
        } else if (this.reloadTicks > 0) {
            // A short attempt was given up
            this.spent = this.reloadTicks > 12 ? 0 : this.spent;
            this.reloadTicks = 0;
        }
        if (this.seen(this.delay).swung) {
            this.swungSinceDecision = true;
        }
    }

    /** He hit the shield of the opponent with an axe. */
    public void shieldBroken() {
        this.shieldLock = Rules.SHIELD_LOCK;
    }

    private int slot(int ago) {
        return Math.floorMod(this.count - Math.min(ago, LENGTH - 1), LENGTH);
    }

    /** The opponent as he was some ticks ago. */
    public FighterState seen(int ago) {
        return this.foes[this.slot(ago)];
    }

    public FighterState seen() {
        return this.seen(this.delay);
    }

    /** From where the opponent sees him: a bit behind, because of the smoothing in the client of the other player. */
    public double seenDistance(FighterState me, FighterState foe) {
        int slot = this.slot(Rules.SEEN_DELAY);
        return foe.distanceFrom(this.myX[slot], this.myY[slot] + me.eye, this.myZ[slot]);
    }

    /** Distance from the eyes of the opponent to the place where he sees this fighter. */
    public double seenFrom(FighterState me, FighterState foe) {
        int slot = this.slot(Rules.SEEN_DELAY);
        return me.distanceFrom(foe.x, foe.y + foe.eye, foe.z, this.myX[slot], this.myY[slot], this.myZ[slot]);
    }

    /** Whether a hit would be fair right now: both from where he is and from where the other sees him. */
    public boolean fairReach(FighterState me, FighterState foe, boolean player) {
        return foe.distanceFrom(me.x, me.y + me.eye, me.z) <= Rules.REACH && (!player || this.seenDistance(me, foe) <= Rules.REACH);
    }

    /**
     * Fills in everything about the opponent. Called once per decision.
     *
     * @param human the one who looks is a human at a screen. He hits what he sees, and nobody measures his reach again.
     */
    public void look(Situation s, FighterState me, Kit kit, Kit foeKit, Traits traits, boolean human) {
        FighterState foe = this.seen();
        s.me.set(me);
        s.kit.set(kit);
        s.foe.set(foe);
        s.foeKit.set(foeKit);
        s.traits.set(traits);
        s.delay = this.delay;

        double dx = foe.x - me.x;
        double dz = foe.z - me.z;
        double distance = Math.sqrt(dx * dx + dz * dz);
        double fx;
        double fz;
        if (distance > 1.0E-3) {
            fx = dx / distance;
            fz = dz / distance;
        } else {
            double yaw = Math.toRadians(me.yaw);
            fx = -Math.sin(yaw);
            fz = Math.cos(yaw);
        }
        s.distance = distance;
        s.up = foe.y - me.y;
        s.myForward = me.vx * fx + me.vz * fz;
        s.myLeft = me.vx * fz - me.vz * fx;
        s.myUp = me.vy;
        // The opponent faces the other way, so his forward is towards this fighter and his left is the other side
        s.foeForward = -(foe.vx * fx + foe.vz * fz);
        s.foeLeft = -(foe.vx * fz - foe.vz * fx);
        s.foeUp = foe.vy;
        s.gap = foe.distanceFrom(me.x, me.y + me.eye, me.z);
        s.seenGap = traits.player && !human ? this.seenDistance(me, foe) : s.gap;
        s.foeGap = human ? me.distanceFrom(foe.x, foe.y + foe.eye, foe.z)
                : traits.player ? this.seenFrom(me, foe) : Math.max(0.0, distance - (me.width + foe.width) * 0.5);
        s.foeAngle = distance > 1.0E-3 ? Math.abs(Rules.wrapDegrees(Rules.yawTo(-fx, -fz) - foe.yaw)) : 0.0F;

        s.sinceFoeShot = this.sinceShot;
        s.foeLoaded = Math.max(0, foeKit.gun.magazine - this.spent);
        double above = me.y + me.height * 0.6 - foe.y - foe.eye;
        float pitchOff = Rules.pitchTo(-dx, above, -dz) - foe.pitch;
        s.foeAim = (float) Math.sqrt(s.foeAngle * s.foeAngle + pitchOff * pitchOff);

        int slot = this.slot(this.delay);
        s.sinceFoeSwing = this.swingAge[slot];
        s.foeShieldLock = this.lockAge[slot];
        s.foeRecharge = Math.min(1.0F, (this.swingAge[slot] + 0.5F) / foeKit.rechargeTicks(foe.held));

        this.habits.observe(s.foeForward, s.foeLeft, foe, distance, s.foeAngle, this.swungSinceDecision,
                Math.min(1.0F, (this.decisionSwingAge + 0.5F) / foeKit.rechargeTicks(foe.held)));
        s.habits.set(this.habits);

        System.arraycopy(this.history, 0, this.history, 5, this.history.length - 5);
        this.history[0] = (float) (s.foeForward / 0.3);
        this.history[1] = (float) (s.foeLeft / 0.3);
        this.history[2] = (float) (s.foeUp / 0.4);
        this.history[3] = this.swungSinceDecision ? 1.0F : 0.0F;
        this.history[4] = foe.using == FighterState.BLOCKING ? 1.0F : 0.0F;
        this.swungSinceDecision = false;
        this.decisionSwingAge = this.swingAge[slot];
        System.arraycopy(this.history, 0, s.history, 0, this.history.length);
    }
}

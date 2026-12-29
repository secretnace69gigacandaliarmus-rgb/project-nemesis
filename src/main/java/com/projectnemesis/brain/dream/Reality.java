package com.projectnemesis.brain.dream;

import com.projectnemesis.brain.net.Cortex;
import com.projectnemesis.brain.net.Region;

import java.util.Random;
import java.util.function.BooleanSupplier;

/**
 * Makes an imagined opponent as dangerous as the real one. A copy made from a few fights plays worse than the player it was
 * made from, and a boss does things nobody can measure. Whoever practices against somebody weaker learns the wrong things,
 * so he first compares: how much damage does he take for the damage he deals, in reality and in his imagination?
 */
public final class Reality {
    private static final int FIGHTS = 48;
    private static final int STEPS = 256;
    /** Some fights are always against a master, because the player can do more than he has shown. */
    private static final float MASTERS = 0.2F;
    private static final int LESSON = 12_000;
    public static final float LEAST_TOUGH = 0.9F;
    public static final float MOST_TOUGH = 4.0F;
    private static final int MAX_LESSONS = 10;

    private final Cortex cortex;
    private final Region mine;
    private Region copy;
    private final Region master;
    private final RealOpponent opponent;
    private final float calm;
    private final Random random;
    private final BooleanSupplier stop;
    private int fights;

    /**
     * @param copy the copy of a real player, null for mobs or if there is none yet
     * @param calm how strictly he follows his best ideas in real fights
     */
    public Reality(Cortex cortex, Region mine, Region copy, Region master, RealOpponent opponent, float calm, Random random, BooleanSupplier stop) {
        this.cortex = cortex;
        this.mine = mine;
        this.copy = copy;
        this.master = master;
        this.opponent = opponent;
        this.calm = calm;
        this.random = random;
        this.stop = stop;
    }

    /** How many fights he has imagined for the comparison. */
    public int fights() {
        return this.fights;
    }

    /** The copy, as strong as the real player. */
    public Region copy() {
        return this.copy;
    }

    /**
     * @param real   damage taken for damage dealt in the latest real fights
     * @param fights number of real fights this is based on. A single one does not say much.
     */
    public void match(float real, int fights) {
        if (this.opponent.isPlayer()) {
            if (this.copy != null) {
                this.strengthenCopy(real, fights);
            }
            this.opponent.masters = MASTERS;
        } else {
            for (int i = 0; i < 3 && !this.stop.getAsBoolean(); i++) {
                double change = Math.pow(real / this.danger(), 0.6 * fights / (fights + 1.0));
                // Hardly ever weaker than he has measured it. Practice may be harder than the real thing, but not easier.
                this.opponent.toughness = (float) Math.max(LEAST_TOUGH, Math.min(MOST_TOUGH, this.opponent.toughness * change));
            }
        }
    }

    /**
     * Now the copy practices against him, until it does as much damage as the real player. It holds on to its habits, so it
     * stays the same player, only without the mistakes of the copy.
     */
    private void strengthenCopy(float real, int fights) {
        this.opponent.masters = 0.0F;
        double weak = Math.log(this.danger());
        double goal = weak + (Math.log(real) - weak) * fights / (fights + 2.0);
        if (goal < weak + 0.1) {
            return;
        }
        Dream lesson = new Dream(this.cortex, this.copy, null, this.mine, this.opponent.reversed(), this.random.nextLong());
        lesson.faithful = true;
        for (int i = 0; i < MAX_LESSONS && !this.stop.getAsBoolean(); i++) {
            int before = lesson.fights();
            lesson.run(lesson.decisions() + LESSON, this.stop);
            this.fights += lesson.fights() - before;
            this.copy = lesson.region();
            if (Math.log(this.danger()) >= goal) {
                return;
            }
        }
    }

    /** Lets him fight for a while without learning anything. */
    public float danger() {
        Dojo dojo = new Dojo(FIGHTS, this.random.nextLong(), this.opponent);
        double[] sums = new double[2];
        dojo.judge(slot -> {
            sums[0] += slot.fight.dealt;
            sums[1] += slot.fight.taken;
            this.fights++;
        });
        Minds minds = new Minds(this.cortex, this.copy, this.master, FIGHTS, this.random);
        float[] middle = new float[FIGHTS * Cortex.WIDTH];
        float[] features = new float[FIGHTS * Cortex.WIDTH];
        float[] hidden = new float[FIGHTS * Region.HIDDEN];
        float[] out = new float[FIGHTS * Policy.SIZE];
        float[] rewards = new float[FIGHTS];
        boolean[] over = new boolean[FIGHTS];
        for (int step = 0; step < STEPS && !this.stop.getAsBoolean(); step++) {
            dojo.observe();
            this.cortex.forward(dojo.view, 0, middle, features, 0, FIGHTS);
            this.mine.forward(features, 0, hidden, 0, out, 0, FIGHTS);
            for (int i = 0; i < FIGHTS; i++) {
                Policy.sample(out, i * Policy.SIZE, dojo.moves[i], dojo.jumps[i], dojo.hands[i], this.calm, this.random, dojo.slots[i].fight.me.choice);
            }
            dojo.observeRivals();
            minds.move(dojo);
            dojo.advance(rewards, over, 0);
        }
        for (Dojo.Slot slot : dojo.slots) {
            sums[0] += slot.fight.dealt;
            sums[1] += slot.fight.taken;
        }
        return (float) ((sums[1] + 1.0) / (sums[0] / this.opponent.health() * 20.0 + 1.0));
    }
}

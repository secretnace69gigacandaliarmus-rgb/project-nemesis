package com.projectnemesis.brain.dream;

import com.projectnemesis.brain.fight.Choice;
import com.projectnemesis.brain.fight.Hand;
import com.projectnemesis.brain.fight.Senses;
import com.projectnemesis.brain.net.Cortex;
import com.projectnemesis.brain.net.Region;

import java.util.Random;
import java.util.function.BooleanSupplier;

/**
 * Learns to beat one opponent by fighting him over and over in imagination. The method is proximal policy optimization:
 * play many fights with the current region, find out which decisions went better or worse than expected, make the good
 * ones more likely, repeat. Only the region of this opponent changes, everything else he knows stays as it is.
 */
public final class Dream {
    private static final int FIGHTS = 48;
    private static final int STEPS = 32;
    private static final int BATCH = 384;
    private static final int ROUNDS = 3;
    private static final int S = Senses.SIZE;
    private static final int F = Cortex.WIDTH;
    private static final int H = Region.HIDDEN;
    private static final int O = Policy.SIZE;
    /** Share of the newest version in the average, so it covers about the last 25 rounds of 160. */
    private static final float AVERAGE = 0.04F;
    /** The result counts the last fights up to this number. */
    private static final int WINDOW = 160;
    /** With a smaller chance to win than this he begins with a weaker version of the opponent. */
    public static final float HOPELESS = 0.25F;
    private static final float FIRST_STEP = 0.3F;
    private static final float WEAKEST = 0.1F;
    /** From this part of the dream on he only fights against the real strength. */
    private static final float SERIOUS = 0.85F;
    /**
     * How much he is drawn to his shield at the beginning, if the opponent is far too strong for him. Who has never raised it at
     * the right moment does not find out what it is good for. This fades away until {@link #TRIED}.
     */
    private static final float NUDGE = 5.0F;
    private static final float TRIED = 0.6F;

    private final Cortex cortex;
    /** What he could do before this dream. */
    private final Region start;
    private final Region region;
    /** What he has learned goes up and down a little all the time. The average of the last while is better than the last moment. */
    private final Region average;
    private final Minds minds;
    private final Dojo dojo;
    private final Random random;

    private int fights;
    private int decisions;
    private int firstWins;
    private int firstLosses;
    private int firstCount;
    private final byte[] recent = new byte[WINDOW];
    private int recentCount;
    private int latest;

    /** The one who can be made weaker, null if he always has his real strength. */
    private RealOpponent opponent;
    private int length;
    private boolean easier;
    private int tried;
    private int beaten;
    private float drawn;

    public float rate = 3.0E-4F;
    public float curiosity = 0.004F;
    /** How strongly he holds on to what already worked. */
    public float loyalty = 0.05F;
    /** Holds on to it even if it does not work, because he wants to stay the one he is. */
    boolean faithful;

    /**
     * @param copy   moves the opponent like a real player, null for mobs
     * @param master moves him if somebody better than the copy is needed
     */
    public Dream(Cortex cortex, Region start, Region copy, Region master, Dojo.Partner partner, long seed) {
        this.cortex = cortex;
        this.start = start.copy();
        this.region = start.copy();
        this.average = start.copy();
        this.random = new Random(seed);
        this.minds = new Minds(cortex, copy, master, FIGHTS, this.random);
        this.dojo = new Dojo(FIGHTS, this.random.nextLong(), partner).judge(this::count);
    }

    /**
     * Whoever loses every fight learns nothing, except to run away. If the opponent is far too strong, he practices against a
     * weaker version first. It gets stronger as soon as he wins most of the fights, and in the end it is the real one.
     *
     * @param decisions length of the whole dream
     */
    public Dream stepByStep(RealOpponent opponent, int decisions) {
        this.opponent = opponent;
        this.length = decisions;
        return this;
    }

    private void nextStep() {
        if (this.opponent == null || this.firstCount < WINDOW || this.before() > HOPELESS) {
            return;
        }
        if (this.decisions > this.length * SERIOUS) {
            if (this.opponent.ease < 1.0F) {
                // From now on it counts again
                this.recentCount = 0;
            }
            this.opponent.ease = 1.0F;
        } else if (!this.easier) {
            this.easier = true;
            this.opponent.ease = FIRST_STEP;
        } else if (this.tried >= 30) {
            float chance = this.beaten / (float) this.tried;
            float change = chance > 0.55F ? 1.15F : chance < 0.25F ? 0.85F : 1.0F;
            this.opponent.ease = Math.max(WEAKEST, Math.min(1.0F, this.opponent.ease * change));
        } else {
            return;
        }
        this.tried = 0;
        this.beaten = 0;
    }

    private void count(Dojo.Slot slot) {
        // Nobody has won against a boss that is still alive
        byte result = (byte) (slot.fight.won ? 1 : slot.fight.lost || !slot.fight.duel ? -1 : 0);
        this.tried++;
        this.beaten += result > 0 ? 1 : 0;
        if (slot.easy) {
            // Says nothing about his chance against the real one
            this.fights++;
            return;
        }
        this.recent[this.latest++ % WINDOW] = result;
        this.recentCount = Math.min(WINDOW, this.recentCount + 1);
        this.fights++;
        if (this.firstCount < WINDOW) {
            this.firstCount++;
            this.firstWins += result > 0 ? 1 : 0;
            this.firstLosses += result < 0 ? 1 : 0;
        }
    }

    /** What he takes with him from this dream. */
    public Region learned() {
        return this.average;
    }

    /** What he is trying out at the moment. */
    public Region region() {
        return this.region;
    }

    public int fights() {
        return this.fights;
    }

    public int decisions() {
        return this.decisions;
    }

    /** Chance to win in the first fights of this dream. An undecided fight against a player counts half. */
    public float before() {
        return this.firstCount == 0 ? 0.5F : (this.firstWins + (this.firstCount - this.firstWins - this.firstLosses) * 0.5F) / this.firstCount;
    }

    /** The same for the latest fights. */
    public float now() {
        if (this.recentCount == 0) {
            return this.before();
        }
        float sum = 0.0F;
        for (int i = 0; i < this.recentCount; i++) {
            sum += this.recent[i] > 0 ? 1.0F : this.recent[i] == 0 ? 0.5F : 0.0F;
        }
        return sum / this.recentCount;
    }

    /** Dreams until so many decisions have been made or someone wakes him up. */
    public void run(int maxDecisions, BooleanSupplier stop) {
        int total = FIGHTS * STEPS;
        float[] features = new float[(total + FIGHTS) * F];
        float[] middle = new float[FIGHTS * F];
        float[] hidden = new float[BATCH * H];
        float[] out = new float[BATCH * O];
        int[] moves = new int[total];
        int[] jumps = new int[total];
        int[] hands = new int[total];
        int[] move = new int[total];
        int[] jump = new int[total];
        int[] hand = new int[total];
        float[] logs = new float[total];
        float[] values = new float[total + FIGHTS];
        float[] rewards = new float[total];
        boolean[] over = new boolean[total];
        float[] advantages = new float[total];
        float[] results = new float[total];
        float[] batch = new float[BATCH * F];
        float[] dOut = new float[BATCH * O];
        float[] dHidden = new float[BATCH * H];
        float[] scratch = new float[32];
        float[] scratch2 = new float[32];
        float[] old = new float[total * O];
        int[] order = new int[total];
        for (int i = 0; i < total; i++) {
            order[i] = i;
        }

        while (this.decisions < maxDecisions && !stop.getAsBoolean()) {
            for (int t = 0; t < STEPS; t++) {
                int row = t * FIGHTS;
                this.dojo.observe();
                this.cortex.forward(this.dojo.view, 0, middle, features, row * F, FIGHTS);
                this.start.forward(features, row * F, hidden, 0, old, row * O, FIGHTS);
                this.region.forward(features, row * F, hidden, 0, out, 0, FIGHTS);
                this.drawToShield(out, FIGHTS);
                for (int i = 0; i < FIGHTS; i++) {
                    Choice choice = this.dojo.slots[i].fight.me.choice;
                    int at = row + i;
                    moves[at] = this.dojo.moves[i];
                    jumps[at] = this.dojo.jumps[i];
                    hands[at] = this.dojo.hands[i];
                    logs[at] = Policy.sample(out, i * O, moves[at], jumps[at], hands[at], 1.0F, this.random, choice);
                    values[at] = out[i * O + Policy.VALUE];
                    move[at] = choice.move;
                    jump[at] = choice.jump;
                    hand[at] = choice.hand;
                }
                this.dojo.observeRivals();
                this.minds.move(this.dojo);
                this.dojo.advance(rewards, over, row);
                if (stop.getAsBoolean()) {
                    return;
                }
            }
            this.dojo.observe();
            this.cortex.forward(this.dojo.view, 0, middle, features, total * F, FIGHTS);
            this.region.forward(features, total * F, hidden, 0, out, 0, FIGHTS);
            for (int i = 0; i < FIGHTS; i++) {
                values[total + i] = out[i * O + Policy.VALUE];
            }
            Returns.compute(rewards, over, values, STEPS, FIGHTS, advantages, results);
            Returns.normalize(advantages, 0, total);
            this.decisions += total;
            this.nextStep();
            // Whoever loses has nothing to hold on to
            float hold = this.faithful ? this.loyalty : this.easier ? 0.0F : this.loyalty * Math.max(0.0F, Math.min(1.0F, (this.now() - 0.4F) / 0.5F));

            for (int round = 0; round < ROUNDS; round++) {
                for (int i = total - 1; i > 0; i--) {
                    int j = this.random.nextInt(i + 1);
                    int swap = order[i];
                    order[i] = order[j];
                    order[j] = swap;
                }
                for (int from = 0; from + BATCH <= total; from += BATCH) {
                    for (int i = 0; i < BATCH; i++) {
                        System.arraycopy(features, order[from + i] * F, batch, i * F, F);
                    }
                    this.region.forward(batch, 0, hidden, 0, out, 0, BATCH);
                    this.drawToShield(out, BATCH);
                    for (int i = 0; i < BATCH; i++) {
                        int at = order[from + i];
                        Policy.learn(out, i * O, dOut, i * O, moves[at], jumps[at], hands[at], move[at], jump[at], hand[at], logs[at],
                                advantages[at], results[at], this.curiosity, 0.5F, 0.2F, 1.0F / BATCH, scratch);
                        Policy.stay(out, i * O, old, at * O, dOut, i * O, moves[at], jumps[at], hands[at], hold / BATCH, scratch, scratch2);
                    }
                    this.region.backward(batch, 0, hidden, dOut, dHidden, null, BATCH);
                    double norm = Math.sqrt(this.region.hidden.gradientSquared() + this.region.output.gradientSquared());
                    float scale = (float) Math.min(1.0, 0.7 / Math.max(1.0E-6, norm));
                    this.region.hidden.step(this.rate, scale);
                    this.region.output.step(this.rate, scale);
                }
            }
            this.average.follow(this.region, AVERAGE);
            this.drawn = this.easier ? NUDGE * Math.max(0.0F, 1.0F - this.decisions / (this.length * TRIED)) : 0.0F;
        }
    }

    /** As long as it lasts this is a part of how he decides, so what he learns takes it into account. */
    private void drawToShield(float[] out, int rows) {
        if (this.drawn > 0.0F) {
            for (int i = 0; i < rows; i++) {
                out[i * O + Policy.HAND + Hand.SHIELD] += this.drawn;
            }
        }
    }
}

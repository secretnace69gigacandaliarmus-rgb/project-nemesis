package com.projectnemesis.brain.dream;

import com.projectnemesis.brain.fight.Choice;
import com.projectnemesis.brain.fight.Hand;
import com.projectnemesis.brain.fight.Move;

import java.util.Random;

/**
 * Reads the output of a region: how much he wants to do each option, and how well he thinks the fight will go. Impossible
 * options are left out before he decides.
 */
public final class Policy {
    public static final int MOVE = 0;
    public static final int JUMP = MOVE + Move.COUNT;
    public static final int HAND = JUMP + 2;
    public static final int VALUE = HAND + Hand.COUNT;
    public static final int SIZE = VALUE + 1;

    private static final int[] STARTS = {MOVE, JUMP, HAND};
    private static final int[] COUNTS = {Move.COUNT, 2, Hand.COUNT};

    private Policy() {
    }

    /**
     * Decides. {@code calm} above 1 makes him prefer his best options more strongly.
     *
     * @return the logarithm of the probability of this choice, needed for learning
     */
    public static float sample(float[] out, int at, int moves, int jumps, int hands, float calm, Random random, Choice choice) {
        double log = 0.0;
        for (int head = 0; head < 3; head++) {
            int mask = head == 0 ? moves : head == 1 ? jumps : hands;
            int start = at + STARTS[head];
            int count = COUNTS[head];
            double sum = sum(out, start, count, mask, calm);
            double pick = random.nextDouble() * sum;
            float max = max(out, start, count, mask);
            int chosen = -1;
            double share = 0.0;
            for (int i = 0; i < count; i++) {
                if ((mask & 1 << i) == 0) {
                    continue;
                }
                double weight = Math.exp((out[start + i] - max) * calm);
                chosen = i;
                share = weight;
                pick -= weight;
                if (pick <= 0.0) {
                    break;
                }
            }
            log += Math.log(Math.max(1.0E-12, share / sum));
            if (head == 0) {
                choice.move = chosen;
            } else if (head == 1) {
                choice.jump = chosen;
            } else {
                choice.hand = chosen;
            }
        }
        return (float) log;
    }

    private static float max(float[] out, int start, int count, int mask) {
        float max = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < count; i++) {
            if ((mask & 1 << i) != 0 && out[start + i] > max) {
                max = out[start + i];
            }
        }
        return max;
    }

    private static double sum(float[] out, int start, int count, int mask, float calm) {
        float max = max(out, start, count, mask);
        double sum = 0.0;
        for (int i = 0; i < count; i++) {
            if ((mask & 1 << i) != 0) {
                sum += Math.exp((out[start + i] - max) * calm);
            }
        }
        return sum;
    }

    /** Probability of every option of one head, 0 for impossible ones. */
    public static void shares(float[] out, int at, int head, int mask, float[] into) {
        int start = at + STARTS[head];
        int count = COUNTS[head];
        float max = max(out, start, count, mask);
        double sum = sum(out, start, count, mask, 1.0F);
        for (int i = 0; i < count; i++) {
            into[i] = (mask & 1 << i) != 0 ? (float) (Math.exp(out[start + i] - max) / sum) : 0.0F;
        }
    }

    /**
     * The learning rule (proximal policy optimization) for one decision. Writes the gradient into {@code d}.
     *
     * @param advantage how much better it went than expected
     * @param result    how it went in total, the value should have predicted this
     * @return whether the decision has changed so much already that it was left alone
     */
    public static boolean learn(float[] out, int at, float[] d, int dAt, int moves, int jumps, int hands,
                                int move, int jump, int hand, float oldLog, float advantage, float result,
                                float curiosity, float valueWeight, float clip, float scale, float[] scratch) {
        double log = 0.0;
        float[] p = scratch;
        for (int head = 0; head < 3; head++) {
            shares(out, at, head, head == 0 ? moves : head == 1 ? jumps : hands, p);
            log += Math.log(Math.max(1.0E-12, p[head == 0 ? move : head == 1 ? jump : hand]));
        }
        double ratio = Math.exp(Math.min(10.0, log - oldLog));
        boolean clipped = advantage >= 0.0F ? ratio > 1.0F + clip : ratio < 1.0F - clip;
        float push = clipped ? 0.0F : (float) (-ratio * advantage);
        for (int head = 0; head < 3; head++) {
            int mask = head == 0 ? moves : head == 1 ? jumps : hands;
            int chosen = head == 0 ? move : head == 1 ? jump : hand;
            shares(out, at, head, mask, p);
            double entropy = 0.0;
            for (int i = 0; i < COUNTS[head]; i++) {
                if (p[i] > 1.0E-9F) {
                    entropy -= p[i] * Math.log(p[i]);
                }
            }
            for (int i = 0; i < COUNTS[head]; i++) {
                float g = 0.0F;
                if ((mask & 1 << i) != 0) {
                    g = push * ((i == chosen ? 1.0F : 0.0F) - p[i]);
                    if (p[i] > 1.0E-9F) {
                        g += curiosity * p[i] * (float) (Math.log(p[i]) + entropy);
                    }
                }
                d[dAt + STARTS[head] + i] = g * scale;
            }
        }
        d[dAt + VALUE] = valueWeight * (out[at + VALUE] - result) * scale;
        return clipped;
    }

    /**
     * Pulls a decision back to what he would have done before he started practicing. What worked so far should only change
     * for a good reason, because an imagined opponent is never exactly like the real one.
     */
    public static void stay(float[] out, int at, float[] old, int oldAt, float[] d, int dAt, int moves, int jumps, int hands, float weight, float[] p, float[] q) {
        for (int head = 0; head < 3; head++) {
            int mask = head == 0 ? moves : head == 1 ? jumps : hands;
            shares(out, at, head, mask, p);
            shares(old, oldAt, head, mask, q);
            for (int i = 0; i < COUNTS[head]; i++) {
                d[dAt + STARTS[head] + i] += (p[i] - q[i]) * weight;
            }
        }
    }

    /** How much of a real decision he would have guessed: half for the movement, half for what the hands do. */
    public static float guessed(float[] out, int at, int moves, int hands, int move, int hand) {
        return (likeliest(out, at + MOVE, Move.COUNT, moves | 1 << move) == move ? 0.5F : 0.0F)
                + (likeliest(out, at + HAND, Hand.COUNT, hands | 1 << hand) == hand ? 0.5F : 0.0F);
    }

    private static int likeliest(float[] out, int start, int count, int mask) {
        int best = -1;
        for (int i = 0; i < count; i++) {
            if ((mask & 1 << i) != 0 && (best < 0 || out[start + i] > out[start + best])) {
                best = i;
            }
        }
        return best;
    }

    /**
     * The learning rule for copying somebody: make what he did more likely.
     *
     * @return the surprise, minus the logarithm of the probability of what he did
     */
    public static float imitate(float[] out, int at, float[] d, int dAt, int moves, int jumps, int hands,
                                int move, int jump, int hand, float scale, float[] scratch) {
        float surprise = 0.0F;
        for (int head = 0; head < 3; head++) {
            int chosen = head == 0 ? move : head == 1 ? jump : hand;
            int mask = (head == 0 ? moves : head == 1 ? jumps : hands) | 1 << chosen;
            shares(out, at, head, mask, scratch);
            surprise -= (float) Math.log(Math.max(1.0E-9F, scratch[chosen]));
            if (d != null) {
                for (int i = 0; i < COUNTS[head]; i++) {
                    d[dAt + STARTS[head] + i] = (scratch[i] - (i == chosen ? 1.0F : 0.0F)) * scale;
                }
            }
        }
        if (d != null) {
            d[dAt + VALUE] = 0.0F;
        }
        return surprise;
    }
}

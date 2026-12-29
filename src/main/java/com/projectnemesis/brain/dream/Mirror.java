package com.projectnemesis.brain.dream;

import com.projectnemesis.brain.fight.Senses;
import com.projectnemesis.brain.net.Cortex;
import com.projectnemesis.brain.net.Region;

import java.util.Random;
import java.util.function.BooleanSupplier;

/**
 * Builds a copy of how somebody fights. It starts with what an average human would do and is pulled towards what this
 * one really did, as long as that also explains moments it was not trained on.
 */
public final class Mirror {
    private static final int BATCH = 128;
    private static final int MAX_ROUNDS = 12;
    private static final float RATE = 4.0E-4F;

    public final Region region;
    /** How surprised the copy is by moments it has not seen, before and after. Lower is better. */
    public final float before;
    public final float after;
    /** Share of what the player did in those moments that the copy would have guessed. */
    public final float guessed;

    private Mirror(Region region, float before, float after, float guessed) {
        this.region = region;
        this.before = before;
        this.after = after;
        this.guessed = guessed;
    }

    public static Mirror learn(Cortex cortex, Region start, Records records, Random random, BooleanSupplier stop) {
        int n = records.size();
        int s = Senses.SIZE;
        int f = Cortex.WIDTH;
        int h = Region.HIDDEN;
        int o = Policy.SIZE;
        // The cortex does not change, so its answer is needed only once per moment
        float[] features = new float[n * f];
        float[] views = new float[BATCH * s];
        float[] middle = new float[BATCH * f];
        for (int from = 0; from < n && !stop.getAsBoolean(); from += BATCH) {
            int rows = Math.min(BATCH, n - from);
            for (int i = 0; i < rows; i++) {
                records.view(from + i, views, i * s);
            }
            cortex.forward(views, 0, middle, features, from * f, rows);
        }

        // Whole stretches of time are kept for the exam, because neighbors look almost the same
        int stretch = Math.max(4, Math.min(40, n / 18));
        int[] train = new int[n];
        int[] exam = new int[n];
        int trains = 0;
        int exams = 0;
        for (int i = 0; i < n; i++) {
            if (i / stretch % 6 == 5) {
                exam[exams++] = i;
            } else {
                train[trains++] = i;
            }
        }
        float[] batch = new float[BATCH * f];
        float[] hidden = new float[BATCH * h];
        float[] out = new float[BATCH * o];
        float[] dOut = new float[BATCH * o];
        float[] dHidden = new float[BATCH * h];
        float[] scratch = new float[32];
        float[] guessed = new float[1];

        Region region = start.copy();
        Region best = start;
        float before = surprise(region, features, records, exam, exams, batch, hidden, out, scratch, guessed);
        float lowest = before;
        float bestGuessed = guessed[0];
        int patience = 0;
        for (int round = 0; round < MAX_ROUNDS && patience < 2 && !stop.getAsBoolean(); round++) {
            for (int i = trains - 1; i > 0; i--) {
                int j = random.nextInt(i + 1);
                int swap = train[i];
                train[i] = train[j];
                train[j] = swap;
            }
            for (int from = 0; from + 16 <= trains && !stop.getAsBoolean(); from += BATCH) {
                int rows = Math.min(BATCH, trains - from);
                for (int i = 0; i < rows; i++) {
                    System.arraycopy(features, train[from + i] * f, batch, i * f, f);
                }
                region.forward(batch, 0, hidden, 0, out, 0, rows);
                for (int i = 0; i < rows; i++) {
                    int row = train[from + i];
                    Policy.imitate(out, i * o, dOut, i * o, records.moves(row), records.jumps(row), records.hands(row),
                            records.move(row), records.jump(row), records.hand(row), 1.0F / rows, scratch);
                }
                region.backward(batch, 0, hidden, dOut, dHidden, null, rows);
                double norm = Math.sqrt(region.hidden.gradientSquared() + region.output.gradientSquared());
                float scale = (float) Math.min(1.0, 1.0 / Math.max(1.0E-6, norm));
                region.hidden.step(RATE, scale);
                region.output.step(RATE, scale);
            }
            float now = surprise(region, features, records, exam, exams, batch, hidden, out, scratch, guessed);
            if (now < lowest - 0.002F) {
                lowest = now;
                bestGuessed = guessed[0];
                best = region.copy();
                patience = 0;
            } else {
                patience++;
            }
        }
        return new Mirror(best, before, lowest, bestGuessed);
    }

    private static float surprise(Region region, float[] features, Records records, int[] rows, int count,
                                  float[] batch, float[] hidden, float[] out, float[] scratch, float[] guessed) {
        guessed[0] = 0.0F;
        if (count == 0) {
            return 0.0F;
        }
        int f = Cortex.WIDTH;
        int o = Policy.SIZE;
        double sum = 0.0;
        for (int from = 0; from < count; from += BATCH) {
            int n = Math.min(BATCH, count - from);
            for (int i = 0; i < n; i++) {
                System.arraycopy(features, rows[from + i] * f, batch, i * f, f);
            }
            region.forward(batch, 0, hidden, 0, out, 0, n);
            for (int i = 0; i < n; i++) {
                int row = rows[from + i];
                sum += Policy.imitate(out, i * o, null, 0, records.moves(row), records.jumps(row), records.hands(row),
                        records.move(row), records.jump(row), records.hand(row), 1.0F, scratch);
                guessed[0] += Policy.guessed(out, i * o, records.moves(row), records.hands(row), records.move(row), records.hand(row)) / count;
            }
        }
        return (float) (sum / count);
    }
}

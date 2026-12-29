package com.projectnemesis.brain.dream;

/** Works out afterwards how good each decision was. */
public final class Returns {
    /** How much later results count for a decision, per decision step. */
    public static final float FORESIGHT = 0.995F;
    private static final float TRACE = 0.95F;

    private Returns() {
    }

    /**
     * Generalized advantage estimation over {@code steps} rows with {@code fights} columns each.
     *
     * @param values has one row more than the others: what he expects after the last step
     */
    public static void compute(float[] rewards, boolean[] over, float[] values, int steps, int fights, float[] advantages, float[] results) {
        for (int fight = 0; fight < fights; fight++) {
            float trace = 0.0F;
            for (int step = steps - 1; step >= 0; step--) {
                int at = step * fights + fight;
                float next = over[at] ? 0.0F : values[at + fights];
                float surprise = rewards[at] + FORESIGHT * next - values[at];
                trace = surprise + (over[at] ? 0.0F : FORESIGHT * TRACE * trace);
                advantages[at] = trace;
                results[at] = trace + values[at];
            }
        }
    }

    /** Shifts and scales the advantages so that they average 0 and spread around 1. */
    public static void normalize(float[] values, int from, int to) {
        double sum = 0.0;
        double squares = 0.0;
        for (int i = from; i < to; i++) {
            sum += values[i];
            squares += values[i] * (double) values[i];
        }
        int n = Math.max(1, to - from);
        double mean = sum / n;
        double spread = Math.sqrt(Math.max(1.0E-8, squares / n - mean * mean));
        for (int i = from; i < to; i++) {
            values[i] = (float) ((values[i] - mean) / spread);
        }
    }
}

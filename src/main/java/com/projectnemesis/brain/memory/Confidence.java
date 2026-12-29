package com.projectnemesis.brain.memory;

/** How sure he is about something he has observed. */
public enum Confidence {
    UNKNOWN,
    WEAK,
    LIKELY,
    CONFIRMED;

    private static final double MIN = 5.0;
    private static final double MANY = 20.0;

    /**
     * @param yes  how often it happened, {@code seen} how often it could have happened
     * @param usual what he would expect from anybody
     */
    public static Confidence of(double yes, double seen, double usual) {
        if (seen < MIN) {
            return UNKNOWN;
        }
        double rate = yes / seen;
        // Half the width of the range in which the true rate lies with 90 percent certainty
        double margin = 1.64 * Math.sqrt(Math.max(0.01, rate * (1.0 - rate)) / seen);
        if (seen >= MANY && margin < 0.12) {
            return CONFIRMED;
        }
        return Math.abs(rate - usual) > margin ? LIKELY : WEAK;
    }
}

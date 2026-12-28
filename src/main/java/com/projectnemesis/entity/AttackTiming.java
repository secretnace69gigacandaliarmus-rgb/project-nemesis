package com.projectnemesis.entity;

/**
 * Turns attack speed into the pause between two swings.
 *
 * <p>Nemesis uses the same attack speed attribute as a player. A sword is therefore quick and an axe is slow,
 * and weapons from other mods get the right pace without any special case.
 */
public final class AttackTiming {
    /** A target cannot be hurt again for half a second. Swinging much faster would be wasted. */
    public static final int MIN_INTERVAL_TICKS = 16;
    /** Even the clumsiest weapon is ready again after three seconds. */
    public static final int MAX_INTERVAL_TICKS = 60;

    private static final double TICKS_PER_SECOND = 20.0;

    private AttackTiming() {
    }

    /**
     * @param attacksPerSecond current value of the attack speed attribute. Broken values from other mods are treated
     *                         as the slowest possible weapon.
     * @param recoveryFactor   1.0 means as fast as a player who always waits for a full charge, higher is slower
     * @return ticks until the next swing is possible
     */
    public static int intervalTicks(double attacksPerSecond, double recoveryFactor) {
        double ticks = TICKS_PER_SECOND / attacksPerSecond * recoveryFactor;
        if (!(ticks > 0.0) || ticks > MAX_INTERVAL_TICKS) {
            return MAX_INTERVAL_TICKS;
        }
        // The small tolerance keeps 20.0000001 from becoming 21.
        return Math.max(MIN_INTERVAL_TICKS, (int) Math.ceil(ticks - 1.0E-4));
    }
}

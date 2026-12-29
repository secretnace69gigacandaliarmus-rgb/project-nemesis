package com.projectnemesis.brain.memory;

import com.projectnemesis.brain.fight.Aim;
import com.projectnemesis.config.NemesisConfig;

/**
 * How experience makes him quicker and steadier. This never gives him more than a very good human player has: he keeps a
 * reaction time, a limited turning speed and a slightly shaky hand.
 */
public final class Skill {
    public static final int MAX_LEVEL = 20;

    private Skill() {
    }

    /** Level 1 to 20. Every level needs a little more than the one before. */
    public static int level(double experience) {
        return Math.min(MAX_LEVEL, 1 + (int) Math.floor(Math.sqrt(Math.max(0.0, experience) / 12.0)));
    }

    /** Experience needed for a level. */
    public static double needed(int level) {
        return 12.0 * (level - 1) * (level - 1);
    }

    private static double share(double experience) {
        return (level(experience) - 1) / (double) (MAX_LEVEL - 1);
    }

    /** From 0, a clumsy beginner, to 1, an excellent player. */
    private static double skill(double experience) {
        double start = switch (NemesisConfig.DIFFICULTY.get()) {
            case EASY -> 0.0;
            case NORMAL -> 0.15;
            case HARD -> 0.4;
            case NIGHTMARE -> 0.7;
        };
        double end = switch (NemesisConfig.DIFFICULTY.get()) {
            case EASY -> 0.35;
            case NORMAL -> 0.7;
            case HARD -> 0.9;
            case NIGHTMARE -> 1.0;
        };
        return start + (end - start) * share(experience);
    }

    /**
     * Ticks until he reacts to something new. A human needs four to five, and what he sees on the screen is another three
     * old. Both together are what counts here.
     */
    public static int delay(double experience) {
        return (int) Math.round(8.5 - 6.0 * skill(experience));
    }

    public static void apply(Aim aim, double experience) {
        double skill = skill(experience);
        aim.speed = (float) (14.0 + 32.0 * skill);
        aim.jitter = (float) (6.5 - 5.7 * skill);
    }
}

package com.projectnemesis.brain.plan;

import com.projectnemesis.brain.memory.Habit;
import com.projectnemesis.brain.memory.PlayerProfile;

import java.util.function.Predicate;

/**
 * Decides how to begin the next fight with a player. It remembers how each approach went (a multi-armed bandit) and weighs
 * that against his character, the habits of the player and the wish to find out more.
 */
public final class Strategist {
    private Strategist() {
    }

    /** @param possible whether an approach can be used at all right now */
    public static Approach choose(PlayerProfile profile, Personality personality, Predicate<Approach> possible) {
        double tries = 1.0;
        for (double[] counts : profile.approaches.values()) {
            tries += counts[1];
        }
        if (tries <= 1.0) {
            // Somebody he has never fought. The quickest way to learn something about him is to attack.
            return Approach.CHARGE;
        }
        Approach best = Approach.CHARGE;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (Approach approach : Approach.values()) {
            if (!possible.test(approach)) {
                continue;
            }
            double score = score(profile, personality, approach, tries);
            if (score > bestScore) {
                bestScore = score;
                best = approach;
            }
        }
        return best;
    }

    static double score(PlayerProfile profile, Personality personality, Approach approach, double tries) {
        double[] counts = profile.approaches.get(approach);
        // The average result, pulled towards 0 as long as there are few of them
        double value = counts[0] / (counts[1] + 2.0);
        double curiosity = personality.curiosity * Math.sqrt(Math.log(tries + 1.0) / (counts[1] + 1.0));
        double character = approach == personality.favorite ? personality.liking : 0.0;
        double habit = switch (approach) {
            case CHARGE -> 0.4 * profile.rate(Habit.BOW) + 0.4 * profile.rate(Habit.CROSSBOW);
            case AMBUSH -> 0.3 * profile.rate(Habit.SHIELD) + 0.1;
            case SNIPE -> 0.3 * (1.0 - profile.rate(Habit.SHIELD)) * profile.rate(Habit.ADVANCE) - 0.15;
            case STALK -> 0.25 * profile.rate(Habit.HEALS_WOUNDED) - 0.1;
        };
        return value + curiosity + character + habit;
    }

    /** @param result from -1 (lost without doing any damage) to 1 (won without taking any) */
    public static void learn(PlayerProfile profile, Approach approach, double result) {
        double[] counts = profile.approaches.get(approach);
        // Recent results count more, because the player learns as well
        counts[0] = counts[0] * 0.9 + Math.max(-1.0, Math.min(1.0, result));
        counts[1] = counts[1] * 0.9 + 1.0;
    }
}

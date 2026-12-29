package com.projectnemesis.brain.plan;

/** Character of a Nemesis. It shifts what he wants, not what he can do. */
public enum Personality {
    /** Patient, likes ambushes. */
    PREDATOR(1.0F, 0.15, Approach.AMBUSH, 0.35),
    /** Careful, waits for the right moment. */
    STRATEGIST(0.85F, 0.2, Approach.STALK, 0.3),
    /** Attacks and attacks. */
    BERSERKER(1.5F, 0.05, Approach.CHARGE, 0.6),
    /** Prefers to shoot. */
    HUNTER(0.95F, 0.15, Approach.SNIPE, 0.35),
    /** Wants an open duel. */
    DUELIST(1.15F, 0.1, Approach.CHARGE, 0.3),
    /** Values his own life. */
    SURVIVOR(0.7F, 0.15, Approach.STALK, 0.2),
    /** Changes all the time. */
    ADAPTED(1.0F, 0.6, Approach.CHARGE, 0.0);

    /** Above 1 dealing damage matters more to him than avoiding it. */
    public final float courage;
    /** How much he likes to try something else. */
    public final double curiosity;
    public final Approach favorite;
    public final double liking;

    Personality(float courage, double curiosity, Approach favorite, double liking) {
        this.courage = courage;
        this.curiosity = curiosity;
        this.favorite = favorite;
        this.liking = liking;
    }

    public static Personality byName(String name) {
        for (Personality personality : values()) {
            if (personality.name().equalsIgnoreCase(name)) {
                return personality;
            }
        }
        return DUELIST;
    }
}

package com.projectnemesis.brain.memory;

/** Habits of players he keeps in mind, and what he would expect from somebody he does not know. */
public enum Habit {
    // Share of the hits
    SWORD(0.6),
    AXE(0.2),
    FIST(0.05),
    CRITICAL(0.2),
    SPRINT_HIT(0.3),
    FULL_SWING(0.6),
    CLOSE_HIT(0.5),
    // Share of the time in a fight
    BOW(0.05),
    CROSSBOW(0.02),
    SHIELD(0.1),
    STRAFE(0.4),
    JUMP(0.15),
    ADVANCE(0.5),
    RETREAT(0.2),
    KEEPS_DISTANCE(0.2),
    HIGH_GROUND(0.1),
    IN_WATER(0.03),
    // Share of the occasions
    FLEES_WOUNDED(0.4),
    HEALS_WOUNDED(0.5),
    USES_POTIONS(0.1),
    USES_TOTEM(0.05),
    HITS_BACK(0.5),
    DODGES(0.3),
    BLOCKS_IN_TIME(0.2);

    /** What an average player does. */
    public final double usual;

    Habit(double usual) {
        this.usual = usual;
    }
}

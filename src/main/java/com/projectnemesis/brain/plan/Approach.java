package com.projectnemesis.brain.plan;

/** Ways to begin a fight with a player. He finds out for every player which one works best. */
public enum Approach {
    /** Runs straight at him. */
    CHARGE,
    /** Sneaks up from behind and strikes first. */
    AMBUSH,
    /** Shoots from a distance as long as there are arrows. */
    SNIPE,
    /** Stays out of sight and waits until his prey is busy or wounded. */
    STALK
}

package com.projectnemesis.brain.fight;

/** What to do with the hands. */
public final class Hand {
    public static final int NOTHING = 0;
    /** Hit with the quick weapon as soon as the opponent is in reach and in the crosshair. */
    public static final int STRIKE = 1;
    /** The same with the axe. It is slower, hits harder and knocks a shield out of the hand. */
    public static final int AXE = 2;
    public static final int SHIELD = 3;
    /** Draw the bow or load the crossbow, and keep it ready. */
    public static final int DRAW = 4;
    public static final int SHOOT = 5;
    /** Eat or drink the best thing against wounds. */
    public static final int HEAL = 6;
    public static final int COUNT = 7;

    private Hand() {
    }
}

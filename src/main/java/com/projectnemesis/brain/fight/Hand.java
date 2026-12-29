package com.projectnemesis.brain.fight;

/** What to do with the hands. */
public final class Hand {
    public static final int NOTHING = 0;
    /** Hit with the quick weapon as soon as the opponent is in reach and in the crosshair. */
    public static final int STRIKE = 1;
    /** The same with the axe. It is slower, hits harder and knocks a shield out of the hand. */
    public static final int AXE = 2;
    public static final int SHIELD = 3;
    /** Draw the bow or load the crossbow, and keep it ready. With a gun: look through the sights. */
    public static final int DRAW = 4;
    /** Let go of the arrow. With a gun: aim through the sights and shoot as long as the opponent is in the crosshair. */
    public static final int SHOOT = 5;
    /** Eat or drink the best thing against wounds. */
    public static final int HEAL = 6;
    /** Shoot from the hip. It is less precise, but he can move faster and does not have to raise the gun first. */
    public static final int HIP = 7;
    public static final int RELOAD = 8;
    public static final int COUNT = 9;

    private static final String[] NAMES = {"nothing", "strike", "axe", "shield", "draw", "shoot", "heal", "hip", "reload"};

    private Hand() {
    }

    public static String name(int hand) {
        return NAMES[hand];
    }

    /** Whether this pulls the trigger of a gun. */
    public static boolean trigger(int hand) {
        return hand == SHOOT || hand == HIP;
    }
}

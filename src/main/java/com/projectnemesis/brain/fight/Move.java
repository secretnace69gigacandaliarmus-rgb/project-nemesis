package com.projectnemesis.brain.fight;

/**
 * Where to walk, seen from someone who looks at his opponent. These are the keys a player can press, plus turning around
 * and running away.
 */
public final class Move {
    public static final int STAND = 0;
    public static final int FORWARD = 1;
    public static final int SPRINT = 2;
    public static final int FORWARD_LEFT = 3;
    public static final int SPRINT_LEFT = 4;
    public static final int FORWARD_RIGHT = 5;
    public static final int SPRINT_RIGHT = 6;
    public static final int LEFT = 7;
    public static final int RIGHT = 8;
    public static final int BACK_LEFT = 9;
    public static final int BACK = 10;
    public static final int BACK_RIGHT = 11;
    public static final int FLEE = 12;
    /** To the next place where the opponent cannot see him, or stay there. */
    public static final int COVER = 13;
    public static final int COUNT = 14;

    /** Direction in steps of 45 degrees to the left, 0 is straight at the opponent. -1 means standing still. */
    private static final int[] OCTANT = {-1, 0, 0, 1, 1, 7, 7, 2, 6, 3, 4, 5, 4, 4};
    private static final String[] NAMES = {"stand", "forward", "sprint", "forward left", "sprint left", "forward right", "sprint right", "left", "right",
            "back left", "back", "back right", "flee", "cover"};

    private Move() {
    }

    public static String name(int move) {
        return NAMES[move];
    }

    public static int octant(int move) {
        return OCTANT[move];
    }

    public static boolean sprints(int move) {
        return move == SPRINT || move == SPRINT_LEFT || move == SPRINT_RIGHT || move == FLEE || move == COVER;
    }

    /** The move that fits a direction (45 degree steps to the left) best. */
    public static int of(int octant, boolean sprinting) {
        return switch (octant & 7) {
            case 0 -> sprinting ? SPRINT : FORWARD;
            case 1 -> sprinting ? SPRINT_LEFT : FORWARD_LEFT;
            case 2 -> LEFT;
            case 3 -> BACK_LEFT;
            case 4 -> sprinting ? FLEE : BACK;
            case 5 -> BACK_RIGHT;
            case 6 -> RIGHT;
            default -> sprinting ? SPRINT_RIGHT : FORWARD_RIGHT;
        };
    }
}

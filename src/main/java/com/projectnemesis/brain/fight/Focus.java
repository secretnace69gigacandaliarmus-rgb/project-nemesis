package com.projectnemesis.brain.fight;

/** Which of several enemies he deals with. The real game and the fights in his head use the same rule. */
public final class Focus {
    /** Closer to the line of fire than this, a friend could be hit. */
    private static final double SHOULDER = 0.75;

    private Focus() {
    }

    /**
     * How urgent an enemy is, the highest value wins.
     *
     * @param danger  damage of one of his hits
     * @param health  share of his health that is left
     * @param current whether he fights this one already
     * @param friends how many of his friends fight this one as well
     */
    public static float score(double distance, boolean sees, boolean hitMe, float danger, float health, boolean current, int friends) {
        return (float) (-distance * 0.3) + (sees ? 3.0F : 0.0F) + (hitMe ? 2.0F : 0.0F) + Math.min(30.0F, danger) * 0.05F + (1.0F - health)
                + (current ? 1.2F : 0.0F) + Math.min(3, friends) * 0.5F;
    }

    /** Whether somebody stands between a shooter and his target. */
    public static boolean inLine(double fromX, double fromZ, double toX, double toZ, double x, double z) {
        double dx = toX - fromX;
        double dz = toZ - fromZ;
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 0.1) {
            return false;
        }
        double along = ((x - fromX) * dx + (z - fromZ) * dz) / length;
        double aside = Math.abs((x - fromX) * dz - (z - fromZ) * dx) / length;
        return along > 0.2 && along < length - 0.4 && aside < SHOULDER;
    }
}

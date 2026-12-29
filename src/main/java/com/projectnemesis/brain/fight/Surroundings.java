package com.projectnemesis.brain.fight;

/** The ground and the others around a fighter. Directions are counted in 45 degree steps to the left, 0 is the opponent. */
public final class Surroundings {
    /** As far as he looks for walls and cliffs, in blocks. */
    public static final float VIEW = 6.0F;

    /** Blocks until something he cannot jump onto. */
    public final float[] clear = new float[8];
    /** Blocks until a deep drop, lava or something similar. */
    public final float[] drop = new float[8];
    /** Blocks until the water begins, or until the land if he is in the water. */
    public final float[] shore = new float[8];
    /** Blocks behind the opponent until a wall, and until a deep drop. */
    public float foeWall = VIEW;
    public float foeDrop = VIEW;
    public boolean sight = true;

    /** The next projectile that comes closer. */
    public boolean projectile;
    public double shotX;
    public double shotY;
    public double shotZ;
    public double shotVx;
    public double shotVy;
    public double shotVz;

    /** Further enemies. */
    public int others;
    public int othersClose;
    public double otherX;
    public double otherZ;
    public float otherDamage;
    public boolean otherShoots;
    public int friends;

    public Surroundings() {
        java.util.Arrays.fill(this.clear, VIEW);
        java.util.Arrays.fill(this.drop, VIEW);
        java.util.Arrays.fill(this.shore, VIEW);
    }

    public void set(Surroundings o) {
        System.arraycopy(o.clear, 0, this.clear, 0, 8);
        System.arraycopy(o.drop, 0, this.drop, 0, 8);
        System.arraycopy(o.shore, 0, this.shore, 0, 8);
        this.foeWall = o.foeWall;
        this.foeDrop = o.foeDrop;
        this.sight = o.sight;
        this.projectile = o.projectile;
        this.shotX = o.shotX;
        this.shotY = o.shotY;
        this.shotZ = o.shotZ;
        this.shotVx = o.shotVx;
        this.shotVy = o.shotVy;
        this.shotVz = o.shotVz;
        this.others = o.others;
        this.othersClose = o.othersClose;
        this.otherX = o.otherX;
        this.otherZ = o.otherZ;
        this.otherDamage = o.otherDamage;
        this.otherShoots = o.otherShoots;
        this.friends = o.friends;
    }
}

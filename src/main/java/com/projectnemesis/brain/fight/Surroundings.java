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
    private double otherRange;
    /** The second closest of them, if there are two. */
    public double secondX;
    public double secondZ;
    private double secondRange;
    /** How many of the enemies go for him, and whether his opponent does. */
    public int huntedBy;
    public boolean foeOnMe;

    /** Those on his side who are close enough to matter. */
    public int friends;
    /** The closest one. */
    public double friendX;
    public double friendZ;
    public float friendHealth;
    private double friendRange;
    /** How many of them fight the same opponent. */
    public int friendsOnFoe;
    /** One of them stands in the line of fire. */
    public boolean friendInLine;
    /** Health of both sides, in players. */
    public float ourHealth;
    public float theirHealth;

    /** Whether it matters where he can hide, because somebody has a gun. */
    public boolean hides;
    /** Blocks to the next place where the opponent cannot see him, and the direction. 0 if he is hidden, {@link #VIEW} if there is none. */
    public float cover = VIEW;
    public int coverOctant = -1;
    /** The same for a place from which he sees the opponent, if he does not at the moment. */
    public float peek = VIEW;
    public int peekOctant = -1;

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
        this.otherRange = o.otherRange;
        this.secondX = o.secondX;
        this.secondZ = o.secondZ;
        this.secondRange = o.secondRange;
        this.huntedBy = o.huntedBy;
        this.foeOnMe = o.foeOnMe;
        this.friends = o.friends;
        this.friendX = o.friendX;
        this.friendZ = o.friendZ;
        this.friendHealth = o.friendHealth;
        this.friendRange = o.friendRange;
        this.friendsOnFoe = o.friendsOnFoe;
        this.friendInLine = o.friendInLine;
        this.ourHealth = o.ourHealth;
        this.theirHealth = o.theirHealth;
        this.hides = o.hides;
        this.cover = o.cover;
        this.coverOctant = o.coverOctant;
        this.peek = o.peek;
        this.peekOctant = o.peekOctant;
    }

    /** Before the others are counted. */
    public void clearCompany() {
        this.others = this.othersClose = this.friends = this.friendsOnFoe = this.huntedBy = 0;
        this.otherShoots = this.foeOnMe = this.friendInLine = false;
        this.ourHealth = this.theirHealth = 0.0F;
    }

    /** One more enemy besides the opponent. Far ones only count if they can shoot. */
    public void enemy(double x, double z, double range, float damage, boolean shoots) {
        if (range > (shoots ? 48.0 : 16.0)) {
            return;
        }
        this.others++;
        this.othersClose += range < 4.0 ? 1 : 0;
        if (this.others == 1 || range < this.otherRange) {
            this.secondX = this.otherX;
            this.secondZ = this.otherZ;
            this.secondRange = this.otherRange;
            this.otherX = x;
            this.otherZ = z;
            this.otherRange = range;
            this.otherDamage = damage;
            this.otherShoots = shoots;
        } else if (this.others == 2 || range < this.secondRange) {
            this.secondX = x;
            this.secondZ = z;
            this.secondRange = range;
        }
    }

    /** One of his own side. */
    public void friend(double x, double z, double range, float health, boolean sameFoe) {
        if (range > 32.0) {
            return;
        }
        this.friends++;
        this.friendsOnFoe += sameFoe ? 1 : 0;
        if (this.friends == 1 || range < this.friendRange) {
            this.friendX = x;
            this.friendZ = z;
            this.friendRange = range;
            this.friendHealth = health;
        }
    }
}

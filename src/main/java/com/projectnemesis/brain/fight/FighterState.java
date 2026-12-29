package com.projectnemesis.brain.fight;

/**
 * Everything about one fighter at one moment. The game and the fights in his head fill in the same class, so the brain
 * cannot tell them apart.
 */
public final class FighterState {
    public static final int SWORD = 0;
    public static final int AXE = 1;
    public static final int BOW = 2;
    public static final int OTHER = 3;
    public static final int GUN = 4;

    public static final int NOTHING = 0;
    public static final int BLOCKING = 1;
    public static final int DRAWING = 2;
    public static final int HEALING = 3;
    /** A mob that prepares an attack, for example a hissing creeper. */
    public static final int CHARGING = 4;
    /** Looks through the sights of a gun. */
    public static final int AIMING = 5;
    public static final int RELOADING = 6;

    public double x;
    public double y;
    public double z;
    /** Distance covered in the last tick. */
    public double vx;
    public double vy;
    public double vz;
    public float yaw;
    public float pitch;
    public float width = 0.6F;
    public float height = 1.8F;
    public float eye = 1.62F;
    public boolean onGround = true;
    public boolean inWater;
    public boolean sprinting;
    public boolean sneaking;
    public boolean burning;
    public float fallen;

    public float health = 20.0F;
    public float maxHealth = 20.0F;
    public float absorption;
    public float food = 20.0F;
    /** Ticks until the next hit counts in full again, 0 to 10. */
    public int invulnerable;

    public int held;
    /** How far the weapon has recharged, 0 to 1. Only known exactly for oneself. */
    public float recharge = 1.0F;
    public int using;
    public int useTicks;
    /** Ticks until the shield works again after an axe hit. */
    public int shieldLock;
    /** Swung the arm in this tick. */
    public boolean swung;

    /** Bullets in the magazine. */
    public int loaded;
    /** How far the sights of the gun are up, 0 to 1. */
    public float sights;
    /** Ticks until the gun can shoot. */
    public float gunWait;
    /** Fired the gun in this tick. */
    public boolean fired;

    public void set(FighterState other) {
        this.x = other.x;
        this.y = other.y;
        this.z = other.z;
        this.vx = other.vx;
        this.vy = other.vy;
        this.vz = other.vz;
        this.yaw = other.yaw;
        this.pitch = other.pitch;
        this.width = other.width;
        this.height = other.height;
        this.eye = other.eye;
        this.onGround = other.onGround;
        this.inWater = other.inWater;
        this.sprinting = other.sprinting;
        this.sneaking = other.sneaking;
        this.burning = other.burning;
        this.fallen = other.fallen;
        this.health = other.health;
        this.maxHealth = other.maxHealth;
        this.absorption = other.absorption;
        this.food = other.food;
        this.invulnerable = other.invulnerable;
        this.held = other.held;
        this.recharge = other.recharge;
        this.using = other.using;
        this.useTicks = other.useTicks;
        this.shieldLock = other.shieldLock;
        this.swung = other.swung;
        this.loaded = other.loaded;
        this.sights = other.sights;
        this.gunWait = other.gunWait;
        this.fired = other.fired;
    }

    /** Whether his hands are busy with something that makes him walk slowly and keeps him from running. */
    public boolean slowed() {
        return this.using == BLOCKING || this.using == DRAWING || this.using == HEALING;
    }

    /** Distance from a point to the nearest point of the hitbox, if its feet stood at the given place. */
    public double distanceFrom(double px, double py, double pz, double atX, double atY, double atZ) {
        double half = this.width * 0.5;
        double dx = Math.max(0.0, Math.abs(px - atX) - half);
        double dz = Math.max(0.0, Math.abs(pz - atZ) - half);
        double dy = py < atY ? atY - py : Math.max(0.0, py - atY - this.height);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    public double distanceFrom(double px, double py, double pz) {
        return this.distanceFrom(px, py, pz, this.x, this.y, this.z);
    }
}

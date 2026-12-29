package com.projectnemesis.brain.fight;

/**
 * A firearm, reduced to the numbers that decide a fight. Times are in ticks, distances in blocks. Without a gun the damage
 * is 0. Where the numbers come from does not matter to the brain, so it can handle guns nobody has thought of yet.
 */
public final class Gun {
    /** Degrees between the crosshair and a typical bullet for each point of spread. */
    private static final double DEGREES_PER_SPREAD = 0.0172275 * 0.41 * 180.0 / Math.PI;

    /** Damage of one shot before armor, all pellets together. */
    public float damage;
    public int pellets = 1;
    /** Share of the damage that ignores armor. */
    public float pierce;
    /** Hits at the head count this many times. */
    public float head = 1.5F;
    /** Up to this distance a bullet does its full damage, behind it only the share {@link #far}. */
    public float range = 30.0F;
    public float far = 0.7F;
    /** Between two shots. For guns with a bolt this includes working the bolt. */
    public float interval = 2.0F;
    public int magazine = 30;
    public int reload = 45;
    /** How far the bullets scatter without aiming, and through the sights. */
    public float hip = 4.5F;
    public float aimed = 0.12F;
    /** Blocks per tick. */
    public float speed = 20.0F;
    /** Until the sights are in front of the eye. */
    public float zoom = 4.0F;
    /** Until the gun is ready after taking it out. */
    public float draw = 8.0F;
    /** Until it can shoot after running. */
    public float sprint = 4.0F;
    /** Degrees the crosshair jumps with every shot. */
    public float kick = 0.6F;
    /** Share of the walking speed it costs to hold the gun, and to aim with it. */
    public float weight = 0.05F;
    public float slow = 0.18F;
    /** Damage and size of the explosion, 0 for ordinary bullets. */
    public float blast;
    public float blastRadius;

    public boolean exists() {
        return this.damage > 0.0F || this.blast > 0.0F;
    }

    public void set(Gun o) {
        this.damage = o.damage;
        this.pellets = o.pellets;
        this.pierce = o.pierce;
        this.head = o.head;
        this.range = o.range;
        this.far = o.far;
        this.interval = o.interval;
        this.magazine = o.magazine;
        this.reload = o.reload;
        this.hip = o.hip;
        this.aimed = o.aimed;
        this.speed = o.speed;
        this.zoom = o.zoom;
        this.draw = o.draw;
        this.sprint = o.sprint;
        this.kick = o.kick;
        this.weight = o.weight;
        this.slow = o.slow;
        this.blast = o.blast;
        this.blastRadius = o.blastRadius;
    }

    /** Spread at the moment. Only the last bit of raising the sights makes it precise. */
    public float spread(float sights) {
        return sights >= 1.0F ? this.aimed : this.hip;
    }

    public float falloff(double distance) {
        return distance <= this.range ? 1.0F : this.far;
    }

    /** What one shot takes from somebody if everything hits the body. */
    public float taken(double distance, Kit victim) {
        float damage = this.damage * this.falloff(distance);
        float normal = Rules.taken(damage * (1.0F - this.pierce), victim);
        float through = Rules.afterProtection(damage * this.pierce, victim.protection);
        return normal + through + this.blast * 0.5F;
    }

    /** Share of the bullets that hit somebody, with the scatter of the gun and an unsteady hand. */
    public float chance(float spread, float shake, double distance, double width, double height) {
        double degrees = Math.sqrt(spread * spread * DEGREES_PER_SPREAD * DEGREES_PER_SPREAD + shake * shake);
        double off = Math.max(0.02, Math.toRadians(degrees) * Math.max(0.5, distance));
        return (float) (within(width * 0.5 / off) * within(height * 0.45 / off));
    }

    /** Share of a bell curve that lies within {@code limit} standard deviations. */
    private static double within(double limit) {
        return Math.sqrt(1.0 - Math.exp(-0.6366 * limit * limit));
    }

    /** Ticks of shooting until somebody is dead, at most {@code 400}. */
    public float ticksToKill(float chance, double distance, Kit victim, float health) {
        float perTick = this.taken(distance, victim) * chance / Math.max(1.0F, this.interval);
        return perTick <= 0.0F ? 400.0F : Math.min(400.0F, health / perTick);
    }

    /** Angle by which bullets of this gun typically miss. */
    public static float degrees(float spread) {
        return (float) (spread * DEGREES_PER_SPREAD);
    }
}

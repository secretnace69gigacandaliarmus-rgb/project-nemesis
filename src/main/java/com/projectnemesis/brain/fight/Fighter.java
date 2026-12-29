package com.projectnemesis.brain.fight;

/** Someone who takes part in an imagined fight. */
public abstract class Fighter {
    public final FighterState state = new FighterState();
    public final Kit kit = new Kit();
    /** The speed that carries over to the next tick. */
    public double velX;
    public double velY;
    public double velZ;
    /** Health including absorption lost and gained since these were last read. */
    public float lost;
    public float gained;

    protected int immune;
    protected float lastHurt;

    public final boolean dead() {
        return this.state.health <= 0.0F;
    }

    /**
     * Damage before armor.
     *
     * @return whether it got through
     */
    public boolean hurt(float damage, double fromX, double fromZ, boolean pushes, boolean ignoresArmor) {
        if (this.dead()) {
            return false;
        }
        boolean fresh = true;
        float counts = damage;
        if (this.immune > 10) {
            if (damage <= this.lastHurt) {
                return false;
            }
            counts = damage - this.lastHurt;
            fresh = false;
        } else {
            this.immune = 20;
        }
        this.lastHurt = damage;
        float real = ignoresArmor ? Rules.afterProtection(counts, this.kit.protection) : Rules.taken(counts, this.kit);
        float absorbed = Math.min(this.state.absorption, real);
        this.state.absorption -= absorbed;
        float before = this.state.health;
        this.state.health = Math.max(0.0F, before - (real - absorbed));
        this.lost += absorbed + before - this.state.health;
        if (fresh && pushes) {
            this.push(0.4, fromX - this.state.x, fromZ - this.state.z, true);
        }
        return true;
    }

    public void heal(float amount) {
        if (!this.dead()) {
            float before = this.state.health;
            this.state.health = Math.min(this.state.maxHealth, before + amount);
            this.gained += this.state.health - before;
        }
    }

    /** Knockback away from the given direction, as in Minecraft. */
    public abstract void push(double strength, double x, double z, boolean first);

    protected final void pushBy(double strength, double x, double z, double keep) {
        if (strength <= 0.0) {
            return;
        }
        double length = Math.sqrt(x * x + z * z);
        if (length < 1.0E-4) {
            return;
        }
        this.velX = this.velX * keep - x / length * strength;
        this.velZ = this.velZ * keep - z / length * strength;
        if (this.state.onGround) {
            this.velY = Math.min(0.4, this.velY * 0.5 + strength);
        }
    }
}

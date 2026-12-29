package com.projectnemesis.brain.fight;

/**
 * What is known about a kind of opponent. For mobs, also those from other mods, these numbers are measured while
 * fighting them. A value below zero means unknown.
 */
public final class Traits {
    public static final float UNKNOWN = -1.0F;

    public boolean player;
    public boolean boss;
    public float width = 0.6F;
    public float height = 1.95F;
    public float maxHealth = 20.0F;
    public float armor;
    public float knockbackResistance;
    /** Blocks per tick when he comes at you. */
    public float speed = 0.12F;

    /** Damage of one hit before armor. */
    public float meleeDamage = UNKNOWN;
    /** Gap between the two hitboxes at which he still hits. */
    public float meleeReach = UNKNOWN;
    public float meleeInterval = UNKNOWN;
    /** Ticks between the start of the movement and the hit. */
    public float meleeWindup;
    public float meleeKnockback;

    public float shotDamage;
    public float shotSpeed;
    public float shotInterval;
    public float shotRange;
    public float shotDrop;
    /** Tries to stay this far away. */
    public float keepDistance;

    public float blastPower;
    public float blastFuse;

    /** An attack that hits everything around him. */
    public float areaDamage;
    public float areaRadius;
    public float areaInterval;
    public float areaWindup;

    public float leap;
    /** Height above the ground at which he flies, 0 for walkers. */
    public float flight;
    public float summons;

    public void set(Traits o) {
        this.player = o.player;
        this.boss = o.boss;
        this.width = o.width;
        this.height = o.height;
        this.maxHealth = o.maxHealth;
        this.armor = o.armor;
        this.knockbackResistance = o.knockbackResistance;
        this.speed = o.speed;
        this.meleeDamage = o.meleeDamage;
        this.meleeReach = o.meleeReach;
        this.meleeInterval = o.meleeInterval;
        this.meleeWindup = o.meleeWindup;
        this.meleeKnockback = o.meleeKnockback;
        this.shotDamage = o.shotDamage;
        this.shotSpeed = o.shotSpeed;
        this.shotInterval = o.shotInterval;
        this.shotRange = o.shotRange;
        this.shotDrop = o.shotDrop;
        this.keepDistance = o.keepDistance;
        this.blastPower = o.blastPower;
        this.blastFuse = o.blastFuse;
        this.areaDamage = o.areaDamage;
        this.areaRadius = o.areaRadius;
        this.areaInterval = o.areaInterval;
        this.areaWindup = o.areaWindup;
        this.leap = o.leap;
        this.flight = o.flight;
        this.summons = o.summons;
    }

    public Traits copy() {
        Traits copy = new Traits();
        copy.set(this);
        return copy;
    }

    /** What anyone knows about another player before the first hit: how far and how fast he hits with what he holds. */
    public void describePlayer(Kit kit, float maxHealth) {
        this.player = true;
        this.width = 0.6F;
        this.height = 1.8F;
        this.maxHealth = maxHealth;
        this.armor = kit.armor;
        this.speed = (float) Rules.SPRINT_SPEED * kit.speed;
        this.meleeDamage = Math.max(kit.swordDamage, kit.axeDamage);
        this.meleeReach = (float) Rules.REACH - 0.3F;
        this.meleeInterval = 20.0F / Math.max(0.1F, kit.swordDamage >= kit.axeDamage ? kit.swordSpeed : kit.axeSpeed);
        this.meleeKnockback = kit.knockback;
        this.shotDamage = kit.shotDamage;
        this.shotSpeed = kit.shotDamage > 0.0F ? kit.shotSpeed : 0.0F;
        this.shotInterval = kit.shotDamage > 0.0F ? kit.drawTicks : 0.0F;
        this.shotRange = kit.shotDamage > 0.0F ? 40.0F : 0.0F;
        this.shotDrop = 0.05F;
        if (kit.gun.exists()) {
            this.shotDamage = kit.gun.damage + kit.gun.blast;
            this.shotSpeed = kit.gun.speed;
            this.shotInterval = kit.gun.interval;
            this.shotRange = 60.0F;
        }
    }
}

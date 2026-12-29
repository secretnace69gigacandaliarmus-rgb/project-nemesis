package com.projectnemesis.brain.fight;

/** What someone wears and carries, reduced to the numbers that matter in a fight. */
public final class Kit {
    public float armor;
    public float toughness;
    /** Sum of the protection enchantments. Each point takes 4 % off, at most 20 points count. */
    public float protection;

    /** The quick weapon: a sword, or the bare fist. Damage of a full hit before armor, and hits per second. */
    public float swordDamage = 1.0F;
    public float swordSpeed = 4.0F;
    /** 0 without an axe. */
    public float axeDamage;
    public float axeSpeed = 1.0F;
    public float knockback;
    public boolean burns;
    public boolean shield;

    /** Damage of a full shot before armor, 0 without a bow or crossbow. */
    public float shotDamage;
    public float shotSpeed = 3.0F;
    public int drawTicks = 20;
    /** A loaded crossbow stays loaded. */
    public boolean keepsCharge;
    public int arrows;

    /** A firearm. Whoever has one with bullets leaves the bow in the backpack. */
    public final Gun gun = new Gun();
    /** Bullets for it in the backpack, without those in the magazine. */
    public int bullets;

    public int heals;
    public float healHealth;
    public int healDuration = 1;
    public float healAbsorption;
    public int healTicks = 32;
    /** Ordinary food only works when hungry. */
    public boolean healNeedsHunger;

    /** Walking speed compared to a player without effects. */
    public float speed = 1.0F;

    public void set(Kit other) {
        this.armor = other.armor;
        this.toughness = other.toughness;
        this.protection = other.protection;
        this.swordDamage = other.swordDamage;
        this.swordSpeed = other.swordSpeed;
        this.axeDamage = other.axeDamage;
        this.axeSpeed = other.axeSpeed;
        this.knockback = other.knockback;
        this.burns = other.burns;
        this.shield = other.shield;
        this.shotDamage = other.shotDamage;
        this.shotSpeed = other.shotSpeed;
        this.drawTicks = other.drawTicks;
        this.keepsCharge = other.keepsCharge;
        this.arrows = other.arrows;
        this.gun.set(other.gun);
        this.bullets = other.bullets;
        this.heals = other.heals;
        this.healHealth = other.healHealth;
        this.healDuration = other.healDuration;
        this.healAbsorption = other.healAbsorption;
        this.healTicks = other.healTicks;
        this.healNeedsHunger = other.healNeedsHunger;
        this.speed = other.speed;
    }

    public Kit copy() {
        Kit copy = new Kit();
        copy.set(this);
        return copy;
    }

    public boolean hasAxe() {
        return this.axeDamage > 0.0F;
    }

    /** With a bow or a crossbow. */
    public boolean canShoot() {
        return this.shotDamage > 0.0F && this.arrows > 0;
    }

    /** @param loaded bullets in the magazine */
    public boolean canFire(int loaded) {
        return this.gun.exists() && (loaded > 0 || this.bullets > 0);
    }

    /** Ticks until the weapon has recharged completely. */
    public float rechargeTicks(int held) {
        return 20.0F / Math.max(0.1F, held == FighterState.AXE ? this.axeSpeed : held == FighterState.SWORD ? this.swordSpeed : 4.0F);
    }

    public float weaponDamage(int held) {
        return held == FighterState.AXE ? this.axeDamage : held == FighterState.SWORD ? this.swordDamage : 1.0F;
    }
}

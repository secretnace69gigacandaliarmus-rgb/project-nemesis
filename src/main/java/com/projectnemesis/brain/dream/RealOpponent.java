package com.projectnemesis.brain.dream;

import com.projectnemesis.brain.fight.Bestiary;
import com.projectnemesis.brain.fight.Fight;
import com.projectnemesis.brain.fight.Kit;
import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.brain.fight.Traits;

import java.util.Random;

/**
 * Sets up imagined fights against somebody he has really met: a player with his equipment and his style, or a kind of mob
 * with the strengths he has measured. Small differences from fight to fight keep him from learning one fight by heart.
 */
public final class RealOpponent implements Dojo.Partner {
    private final Sparring sparring;
    /** His own equipment. */
    private final Kit mine;
    private final double experienceSpeed;
    private final double experienceJitter;
    private final int delay;
    private final float courage;

    // A player
    private final Kit theirs;
    private final Style style;
    private final boolean copied;
    /** Share of the fights against a master with the same equipment instead of the copy. */
    float masters;

    // Or a mob
    private final Traits traits;
    private final int group;
    /** Somebody has a gun, so there should be something to hide behind. */
    private boolean guns;
    /** 1 as he has measured it, more if the real one is more dangerous than that. */
    float toughness = 1.0F;
    /** Below 1 it is weaker than the real one, so that there is something to win at the beginning. See {@link Dream#stepByStep}. */
    float ease = 1.0F;
    /** Another Nemesis. Only between two of them the shield arm gets tired. */
    private boolean kin;

    private RealOpponent(Kit mine, float turnSpeed, float jitter, int delay, float courage, Kit theirs, Style style, boolean copied, Traits traits, int group, long seed) {
        this.sparring = new Sparring(new Random(seed));
        this.mine = mine.copy();
        this.experienceSpeed = turnSpeed;
        this.experienceJitter = jitter;
        this.delay = delay;
        this.courage = courage;
        this.theirs = theirs == null ? null : theirs.copy();
        this.style = style;
        this.copied = copied;
        this.traits = traits == null ? null : traits.copy();
        this.group = Math.max(1, Math.min(Fight.MAX_MOBS, group));
    }

    /** @param copied whether there is a copy of this player that can move the opponent */
    public static RealOpponent player(Kit mine, float turnSpeed, float jitter, int delay, float courage, Kit theirs, Style style, boolean copied, long seed) {
        return new RealOpponent(mine, turnSpeed, jitter, delay, courage, theirs, style, copied, null, 1, seed);
    }

    public static RealOpponent mob(Kit mine, float turnSpeed, float jitter, int delay, float courage, Traits traits, int group, long seed) {
        return new RealOpponent(mine, turnSpeed, jitter, delay, courage, null, null, false, traits, group, seed);
    }

    /** The same fights with changed roles: now the copy of the player has to beat him. */
    Dojo.Partner reversed() {
        Style his = new Style();
        his.turnSpeed = (float) this.experienceSpeed;
        his.jitter = (float) this.experienceJitter;
        return (slot, random) -> {
            Fight fight = slot.fight;
            fight.prepare(this.guns ? this.sparring.cover(random) : this.sparring.ground(random), true);
            fight.me.kit.set(this.theirs);
            this.vary(fight.me.kit, random);
            fight.me.aim.speed = this.style.turnSpeed;
            fight.me.aim.jitter = this.style.jitter;
            fight.courage = 1.0F;
            fight.rival.kit.set(this.mine);
            this.vary(fight.rival.kit, random);
            this.meet(fight, random);
            slot.network = true;
            slot.copied = false;
            fight.me.tires = false;
            fight.rival.tires = false;
            slot.knowledge = null;
            slot.human.start(his, random);
            Sparring.applyStyle(fight.rival, his);
            fight.limit = 900;
            fight.begin(4, this.delay);
        };
    }

    private void meet(Fight fight, Random random) {
        fight.startRival(this.guns ? 3.0 + random.nextDouble() * random.nextDouble() * 42.0 : 2.5 + random.nextDouble() * 12.0);
        Sparring.takeUp(fight.me, random);
        Sparring.takeUp(fight.rival, random);
    }

    boolean isPlayer() {
        return this.traits == null;
    }

    float health() {
        return this.traits == null ? 20.0F : Math.max(1.0F, this.traits.maxHealth);
    }

    public float toughness() {
        return this.toughness;
    }

    public RealOpponent toughness(float toughness) {
        this.toughness = toughness;
        return this;
    }

    public float ease() {
        return this.ease;
    }

    public float masters() {
        return this.masters;
    }

    public RealOpponent masters(float share) {
        this.masters = share;
        return this;
    }

    public RealOpponent kin(boolean kin) {
        this.kin = kin;
        return this;
    }

    public RealOpponent guns(boolean guns) {
        this.guns = guns;
        return this;
    }

    @Override
    public void prepare(Dojo.Slot slot, Random random) {
        Fight fight = slot.fight;
        fight.prepare(this.guns && this.traits == null ? this.sparring.cover(random) : this.sparring.ground(random), this.traits == null);
        fight.me.kit.set(this.mine);
        this.vary(fight.me.kit, random);
        fight.me.aim.speed = (float) this.experienceSpeed;
        fight.me.aim.jitter = (float) this.experienceJitter;
        fight.courage = this.courage;
        slot.network = false;
        slot.copied = false;
        slot.easy = this.ease < 1.0F;
        slot.knowledge = null;
        if (this.traits == null) {
            fight.rival.kit.set(this.theirs);
            this.vary(fight.rival.kit, random);
            this.meet(fight, random);
            int kind = random.nextInt(10);
            // Mostly the copy. The scripts fill in what the copy has not seen, and keep him ready for surprises.
            Style style = kind < 9 ? this.style : Style.random(random);
            boolean master = random.nextFloat() < this.masters;
            slot.network = master || this.copied && kind < 7;
            slot.copied = slot.network && !master;
            fight.rival.tires = this.kin;
            fight.me.tires = this.kin;
            slot.human.start(style, random);
            Sparring.applyStyle(fight.rival, style);
            fight.limit = 900;
            fight.begin(this.delay, slot.network ? 4 : style.delay);
        } else {
            int count = this.group == 1 ? 1 : 1 + random.nextInt(this.group);
            for (int i = 0; i < count; i++) {
                fight.addMob(toughened(varied(this.traits, random), this.toughness * this.ease), 3.0 + random.nextDouble() * (this.guns ? 16.0 : 9.0))
                        .unpredictable(random);
            }
            Sparring.takeUp(fight.me, random);
            fight.me.tires = false;
            slot.knowledge = this.traits;
            // Enough time to be careful, also against somebody with a lot of health
            double hits = this.traits.maxHealth * count / Math.max(1.0, this.mine.swordDamage * 0.8);
            double time = hits * 60.0 / Math.max(0.5, this.mine.swordSpeed);
            if (this.mine.gun.exists()) {
                double perTick = (this.mine.gun.damage + this.mine.gun.blast) * 0.3 / Math.max(1.0F, this.mine.gun.interval);
                time = Math.min(time, this.traits.maxHealth * count * 2.0 / Math.max(0.05, perTick));
            }
            fight.limit = (int) Math.max(this.traits.boss ? 1200 : 700, Math.min(3600.0, time));
            fight.begin(this.delay, 3);
        }
    }

    private void vary(Kit kit, Random random) {
        if (kit.heals > 0) {
            kit.heals = random.nextInt(kit.heals + 1);
        }
        if (kit.arrows > 0 && random.nextInt(3) == 0) {
            kit.arrows = random.nextInt(kit.arrows + 1);
        }
        if (kit.bullets > 0 && random.nextInt(4) == 0) {
            kit.bullets = random.nextInt(kit.bullets + 1);
        }
        kit.armor = Math.max(0.0F, kit.armor + random.nextInt(3) - 1);
    }

    /**
     * What he measured is never exact, and unknown numbers are filled in with typical ones. The real one is rather a bit more
     * dangerous: nobody has seen its farthest hit yet.
     */
    private static Traits varied(Traits measured, Random random) {
        Traits t = measured.copy();
        t.speed *= 0.92F + random.nextFloat() * 0.25F;
        boolean attacks = t.meleeDamage > 0.0F || t.shotDamage > 0.0F || t.blastPower > 0.0F || t.areaDamage > 0.0F;
        if (t.meleeDamage < 0.0F && !attacks) {
            t.meleeDamage = 3.0F + random.nextFloat() * 5.0F;
        }
        if (t.meleeDamage > 0.0F) {
            t.meleeDamage *= 0.85F + random.nextFloat() * 0.3F;
            t.meleeReach = t.meleeReach < 0.0F ? 0.7F + random.nextFloat() * 0.8F : t.meleeReach * (0.92F + random.nextFloat() * 0.3F);
            t.meleeInterval = t.meleeInterval <= 0.0F ? 20.0F : t.meleeInterval * (0.83F + random.nextFloat() * 0.25F);
        }
        if (t.shotDamage < 0.0F) {
            t.shotDamage = 3.0F + random.nextFloat() * 4.0F;
        }
        if (t.areaDamage < 0.0F) {
            t.areaDamage = 0.0F;
        }
        return t;
    }

    /** More dangerous in every way a little, because he does not know what makes the real one so dangerous. */
    private static Traits toughened(Traits t, float toughness) {
        float force = (float) Math.sqrt(toughness);
        float haste = (float) Math.pow(toughness, 0.3);
        t.meleeDamage *= force;
        t.shotDamage *= force;
        t.areaDamage *= force;
        t.meleeInterval = Math.max(8.0F, t.meleeInterval / haste);
        t.shotInterval /= haste;
        t.areaInterval /= haste;
        t.meleeReach *= (float) Math.pow(toughness, 0.15);
        t.speed *= (float) Math.pow(toughness, 0.1);
        return t;
    }

    /** Used where he has never seen the equipment of the other one. */
    public static Kit guessKit(Kit mine, Random random) {
        Kit kit = new Kit();
        Bestiary.equip(kit, Math.min(1.0, mine.armor / 20.0), random);
        return kit;
    }
}

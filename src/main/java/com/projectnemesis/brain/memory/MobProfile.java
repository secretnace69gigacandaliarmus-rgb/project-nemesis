package com.projectnemesis.brain.memory;

import com.projectnemesis.brain.dream.Reality;
import com.projectnemesis.brain.fight.Traits;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;

/**
 * What he knows about one kind of mob or boss, no matter which mod it comes from. It begins with what the game tells about
 * any living being and is corrected by what he sees it do.
 */
public final class MobProfile {
    /** Registry name, for example {@code minecraft:zombie}. */
    public final String key;
    public int fights;
    public int wins;
    public int losses;
    public long lastMet;
    public final Traits traits = new Traits();
    /** How often each number was measured. More measurements move it less. */
    private int hitsSeen;
    private int shotsSeen;
    private int areasSeen;
    private int intervalsSeen;
    private int shotIntervalsSeen;
    private int speedsSeen;
    private boolean started;
    /** Moves an arm when it hits. */
    private boolean swings;
    public int summons;
    /** Most of them at once, so he can practice against a group. */
    public int group = 1;

    public final Danger danger = new Danger();
    /** How much more dangerous it is than its numbers. In his imagination it gets this much stronger. */
    public float toughness = 1.0F;

    public int dreams;
    public float chanceAtFirst = -1.0F;
    public float chance = -1.0F;

    public MobProfile(String key) {
        this.key = key;
    }

    /** The first impression, from attributes that every living being has. Later observations are not overwritten. */
    public void firstLook(Traits impression) {
        if (this.started) {
            // Size and health may differ between individuals, take the strongest seen so far
            this.traits.maxHealth = Math.max(this.traits.maxHealth, impression.maxHealth);
            this.traits.armor = Math.max(this.traits.armor, impression.armor);
            this.traits.boss |= impression.boss;
            return;
        }
        this.started = true;
        this.traits.set(impression);
    }

    public boolean known() {
        return this.started;
    }

    /** How much he has seen of it, 0 to 1. */
    public float confidence() {
        int kinds = Math.min(4, this.hitsSeen + this.shotsSeen + this.areasSeen);
        return Math.min(1.0F, kinds / 8.0F + Math.min(8, this.fights) / 16.0F);
    }

    // ------------------------------------------------------------------ Observations

    /**
     * Whether damage from close up was a blow. Whoever moves an arm for his blows but hurts him without that has done something
     * else, like the roar of a ravager: it reaches farther and says nothing about how often the blows come.
     */
    public boolean isBlow(boolean armMoves) {
        this.swings |= armMoves;
        return armMoves || !this.swings;
    }

    public void sawHit(float damage, double gap, boolean pushed) {
        this.hitsSeen++;
        this.traits.meleeDamage = blend(this.traits.meleeDamage, damage, this.hitsSeen);
        this.traits.meleeReach = this.traits.meleeReach < 0.0F ? (float) Math.max(0.3, gap)
                // The largest distance matters, a close hit says little about the reach
                : (float) Math.max(this.traits.meleeReach * 0.99F, Math.min(gap, this.traits.meleeReach + 1.0F));
        if (pushed) {
            this.traits.meleeKnockback = Math.min(4.0F, this.traits.meleeKnockback + 0.25F);
        }
    }

    public void sawInterval(int ticks) {
        if (ticks >= 5 && ticks <= 300) {
            this.intervalsSeen++;
            float now = this.traits.meleeInterval;
            // What counts is how soon it can hit again. A long pause only means that he was out of its reach.
            this.traits.meleeInterval = this.intervalsSeen == 1 && now <= 0.0F ? ticks
                    : ticks < now ? now + (ticks - now) * 0.5F : ticks < now * 1.6F ? now + (ticks - now) * 0.02F : now;
        }
    }

    public void sawShot(double speed, double distance, int interval) {
        this.shotsSeen++;
        if (this.traits.shotDamage <= 0.0F) {
            this.traits.shotDamage = Traits.UNKNOWN;
        }
        this.traits.shotSpeed = blend(this.traits.shotSpeed, (float) Mth.clamp(speed, 0.1, 5.0), this.shotsSeen);
        this.traits.shotRange = Math.max(this.traits.shotRange, (float) Math.min(40.0, distance + 2.0));
        if (interval >= 3 && interval <= 400) {
            this.shotIntervalsSeen++;
            this.traits.shotInterval = blend(this.traits.shotInterval, interval, this.shotIntervalsSeen);
        } else if (this.traits.shotInterval <= 0.0F) {
            this.traits.shotInterval = 40.0F;
        }
    }

    public void sawShotDamage(float damage) {
        this.traits.shotDamage = this.traits.shotDamage <= 0.0F ? damage : this.traits.shotDamage + (damage - this.traits.shotDamage) * 0.25F;
        if (this.traits.shotSpeed <= 0.0F) {
            this.traits.shotSpeed = 1.2F;
            this.traits.shotRange = Math.max(this.traits.shotRange, 16.0F);
            this.traits.shotInterval = Math.max(this.traits.shotInterval, 40.0F);
        }
    }

    /** Damage without a hit or a projectile: an explosion, a shock wave, a scream. */
    public void sawArea(float damage, double distance, int interval) {
        this.areasSeen++;
        this.traits.areaDamage = blend(this.traits.areaDamage, damage, this.areasSeen);
        this.traits.areaRadius = Math.max(this.traits.areaRadius, (float) Math.min(16.0, distance + 0.5));
        this.traits.areaInterval = interval > 10 && interval < 600 ? interval : Math.max(this.traits.areaInterval, 80.0F);
        this.traits.areaWindup = Math.max(this.traits.areaWindup, 15.0F);
    }

    public void sawSpeed(double blocksPerTick) {
        this.speedsSeen++;
        float now = this.traits.speed;
        this.traits.speed = Mth.clamp(this.speedsSeen < 20 ? Math.max(now, (float) blocksPerTick)
                : blocksPerTick > now ? now + (float) (blocksPerTick - now) * 0.1F : now * 0.9995F, 0.02F, 0.6F);
    }

    public void sawFlying(double height) {
        this.traits.flight = blend(this.traits.flight, (float) Mth.clamp(height, 0.5, 12.0), 8);
    }

    private static float blend(float before, float now, int count) {
        return count <= 1 || before < 0.0F ? now : before + (now - before) / Math.min(8, count);
    }

    // ------------------------------------------------------------------ Saving

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Key", this.key);
        tag.putInt("Fights", this.fights);
        tag.putInt("Wins", this.wins);
        tag.putInt("Losses", this.losses);
        tag.putLong("LastMet", this.lastMet);
        tag.putIntArray("Seen", new int[]{this.hitsSeen, this.shotsSeen, this.areasSeen, this.intervalsSeen, this.shotIntervalsSeen, this.speedsSeen});
        tag.putBoolean("Started", this.started);
        tag.putBoolean("Swings", this.swings);
        tag.putInt("Summons", this.summons);
        tag.putInt("Group", this.group);
        tag.put("Danger", this.danger.save());
        tag.putFloat("Toughness", this.toughness);
        tag.putInt("Dreams", this.dreams);
        tag.putFloat("ChanceAtFirst", this.chanceAtFirst);
        tag.putFloat("Chance", this.chance);
        tag.put("Traits", KitTags.save(this.traits));
        return tag;
    }

    public static MobProfile load(CompoundTag tag) {
        MobProfile p = new MobProfile(tag.getString("Key"));
        p.fights = Math.max(0, tag.getInt("Fights"));
        p.wins = Math.max(0, tag.getInt("Wins"));
        p.losses = Math.max(0, tag.getInt("Losses"));
        p.lastMet = tag.getLong("LastMet");
        int[] seen = tag.getIntArray("Seen");
        if (seen.length == 6) {
            p.hitsSeen = seen[0];
            p.shotsSeen = seen[1];
            p.areasSeen = seen[2];
            p.intervalsSeen = seen[3];
            p.shotIntervalsSeen = seen[4];
            p.speedsSeen = seen[5];
        }
        p.started = tag.getBoolean("Started");
        p.swings = tag.getBoolean("Swings");
        p.summons = Math.max(0, tag.getInt("Summons"));
        p.group = Mth.clamp(tag.getInt("Group"), 1, 6);
        p.danger.load(tag.getCompound("Danger"));
        float toughness = tag.getFloat("Toughness");
        p.toughness = Float.isFinite(toughness) && toughness > 0.0F ? Mth.clamp(toughness, Reality.LEAST_TOUGH, Reality.MOST_TOUGH) : 1.0F;
        p.dreams = Math.max(0, tag.getInt("Dreams"));
        p.chanceAtFirst = tag.contains("ChanceAtFirst") ? tag.getFloat("ChanceAtFirst") : -1.0F;
        p.chance = tag.contains("Chance") ? tag.getFloat("Chance") : -1.0F;
        KitTags.load(tag.getCompound("Traits"), p.traits);
        return p;
    }
}

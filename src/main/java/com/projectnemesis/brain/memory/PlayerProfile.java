package com.projectnemesis.brain.memory;

import com.projectnemesis.brain.fight.Kit;
import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.brain.plan.Approach;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/** Everything he has learned about one player by watching him. Every player has a profile of his own. */
public final class PlayerProfile {
    /** Old observations slowly count less, because people change. */
    private static final double FADE = 0.9985;
    private static final double MAX_SEEN = 4000.0;

    public final UUID id;
    public String name;
    public int fights;
    public int wins;
    public int losses;
    public float dealt;
    public float taken;
    public final Danger danger = new Danger();
    /** How often he has practiced since the last real fight. Not saved. */
    public int practices;
    public long lastMet;
    /** Average distance at which this player hits, eyes to hitbox. */
    public float hitDistance = 2.5F;
    public float fightDistance = 3.0F;
    /** What this player has shown so far. */
    public final Kit kit = new Kit();
    public boolean kitKnown;
    /** Whether a gun was used in the last fight. */
    public boolean guns;

    // What he has learned in his dreams
    public int dreams;
    public float chanceAtFirst = -1.0F;
    public float chance = -1.0F;
    /** Share of the movements and hits of this player that he would have guessed. */
    public float understanding;

    private final Map<Habit, double[]> habits = new EnumMap<>(Habit.class);
    public final Map<Approach, double[]> approaches = new EnumMap<>(Approach.class);

    public PlayerProfile(UUID id, String name) {
        this.id = id;
        this.name = name;
        for (Habit habit : Habit.values()) {
            this.habits.put(habit, new double[2]);
        }
        for (Approach approach : Approach.values()) {
            this.approaches.put(approach, new double[2]);
        }
    }

    /** @param result 1 he has won, -1 he has lost, 0 nobody has */
    public void fought(int result, float dealt, float taken, long time) {
        this.fights++;
        this.wins += result > 0 ? 1 : 0;
        this.losses += result < 0 ? 1 : 0;
        this.dealt += dealt;
        this.taken += taken;
        this.lastMet = time;
        this.practices = 0;
        this.danger.add(dealt, taken);
    }

    // ------------------------------------------------------------------ Habits

    /** One occasion on which this habit could have shown. */
    public void observe(Habit habit, boolean yes) {
        double[] counts = this.habits.get(habit);
        double fade = counts[1] > MAX_SEEN ? MAX_SEEN / (counts[1] + 1.0) : counts[1] > 100.0 ? FADE : 1.0;
        counts[0] = counts[0] * fade + (yes ? 1.0 : 0.0);
        counts[1] = counts[1] * fade + 1.0;
    }

    public double seen(Habit habit) {
        return this.habits.get(habit)[1];
    }

    /** What he expects. Without observations this is what anybody would do. */
    public double rate(Habit habit) {
        double[] counts = this.habits.get(habit);
        return (counts[0] + 4.0 * habit.usual) / (counts[1] + 4.0);
    }

    public Confidence confidence(Habit habit) {
        double[] counts = this.habits.get(habit);
        return Confidence.of(counts[0], counts[1], habit.usual);
    }

    /** The profile as a way to fight, for practice before he has seen enough to copy this player exactly. */
    public Style style() {
        Style style = new Style();
        style.delay = 4;
        style.turnSpeed = 32.0F;
        style.jitter = 2.5F;
        style.patience = this.rate(Habit.FULL_SWING) > 0.5 ? 0.92F : 0.4F;
        style.waitDistance = Mth.clamp(this.fightDistance, 1.5F, 5.0F);
        style.jump = (float) this.rate(Habit.CRITICAL);
        style.strafe = (float) this.rate(Habit.STRAFE);
        style.sprint = (float) Mth.clamp(this.rate(Habit.SPRINT_HIT) * 1.5, 0.1, 1.0);
        style.block = (float) Mth.clamp(this.rate(Habit.SHIELD) * 1.5, 0.0, 1.0);
        style.turtle = this.rate(Habit.SHIELD) > 0.55;
        style.axeFan = this.rate(Habit.AXE) > this.rate(Habit.SWORD);
        style.axeAgainstShield = this.rate(Habit.AXE) > 0.15 ? 0.8F : 0.2F;
        style.fleeHealth = this.rate(Habit.FLEES_WOUNDED) > 0.5 ? 0.35F : 0.0F;
        style.healHealth = this.rate(Habit.HEALS_WOUNDED) > 0.4 ? 0.5F : 0.2F;
        style.shootWill = (float) Mth.clamp((this.rate(Habit.BOW) + this.rate(Habit.CROSSBOW)) * 3.0, 0.0, 1.0);
        style.shootDistance = this.rate(Habit.KEEPS_DISTANCE) > 0.4 ? 5.0F : 9.0F;
        return style;
    }

    // ------------------------------------------------------------------ Saving

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", this.id);
        tag.putString("Name", this.name);
        tag.putInt("Fights", this.fights);
        tag.putInt("Wins", this.wins);
        tag.putInt("Losses", this.losses);
        tag.putFloat("Dealt", this.dealt);
        tag.putFloat("Taken", this.taken);
        tag.put("Danger", this.danger.save());
        tag.putLong("LastMet", this.lastMet);
        tag.putFloat("HitDistance", this.hitDistance);
        tag.putFloat("FightDistance", this.fightDistance);
        tag.putInt("Dreams", this.dreams);
        tag.putFloat("ChanceAtFirst", this.chanceAtFirst);
        tag.putFloat("Chance", this.chance);
        tag.putFloat("Understanding", this.understanding);
        tag.putBoolean("Guns", this.guns);
        if (this.kitKnown) {
            tag.put("Kit", KitTags.save(this.kit));
        }
        tag.put("Habits", saveCounts(this.habits));
        tag.put("Approaches", saveCounts(this.approaches));
        return tag;
    }

    public static PlayerProfile load(CompoundTag tag) {
        PlayerProfile p = new PlayerProfile(tag.getUUID("Id"), tag.getString("Name"));
        p.fights = Math.max(0, tag.getInt("Fights"));
        p.wins = Math.max(0, tag.getInt("Wins"));
        p.losses = Math.max(0, tag.getInt("Losses"));
        p.dealt = finite(tag.getFloat("Dealt"), 0.0F);
        p.taken = finite(tag.getFloat("Taken"), 0.0F);
        p.danger.load(tag.getCompound("Danger"));
        p.lastMet = tag.getLong("LastMet");
        p.hitDistance = tag.contains("HitDistance") ? Mth.clamp(finite(tag.getFloat("HitDistance"), 2.5F), 0.0F, 10.0F) : 2.5F;
        p.fightDistance = tag.contains("FightDistance") ? Mth.clamp(finite(tag.getFloat("FightDistance"), 3.0F), 0.0F, 40.0F) : 3.0F;
        p.dreams = Math.max(0, tag.getInt("Dreams"));
        p.chanceAtFirst = tag.contains("ChanceAtFirst") ? finite(tag.getFloat("ChanceAtFirst"), -1.0F) : -1.0F;
        p.chance = tag.contains("Chance") ? finite(tag.getFloat("Chance"), -1.0F) : -1.0F;
        p.understanding = Mth.clamp(finite(tag.getFloat("Understanding"), 0.0F), 0.0F, 1.0F);
        p.guns = tag.getBoolean("Guns");
        p.kitKnown = tag.contains("Kit");
        if (p.kitKnown) {
            KitTags.load(tag.getCompound("Kit"), p.kit);
        }
        loadCounts(tag.getCompound("Habits"), p.habits);
        loadCounts(tag.getCompound("Approaches"), p.approaches);
        return p;
    }

    private static float finite(float value, float otherwise) {
        return Float.isFinite(value) ? value : otherwise;
    }

    private static <E extends Enum<E>> CompoundTag saveCounts(Map<E, double[]> counts) {
        CompoundTag tag = new CompoundTag();
        counts.forEach((key, value) -> {
            CompoundTag entry = new CompoundTag();
            entry.putDouble("Yes", value[0]);
            entry.putDouble("Seen", value[1]);
            tag.put(key.name(), entry);
        });
        return tag;
    }

    /** Unknown names are ignored and damaged numbers count as never seen. */
    private static <E extends Enum<E>> void loadCounts(CompoundTag tag, Map<E, double[]> counts) {
        counts.forEach((key, value) -> {
            CompoundTag entry = tag.getCompound(key.name());
            double yes = entry.getDouble("Yes");
            double seen = entry.getDouble("Seen");
            if (Double.isFinite(yes) && Double.isFinite(seen) && seen >= 0.0) {
                value[0] = yes;
                value[1] = seen;
            }
        });
    }
}

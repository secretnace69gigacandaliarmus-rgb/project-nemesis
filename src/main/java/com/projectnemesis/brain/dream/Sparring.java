package com.projectnemesis.brain.dream;

import com.projectnemesis.brain.fight.Bestiary;
import com.projectnemesis.brain.fight.Body;
import com.projectnemesis.brain.fight.Fight;
import com.projectnemesis.brain.fight.FighterState;
import com.projectnemesis.brain.fight.Ground;
import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.brain.fight.Traits;

import java.util.Random;

/** Sets up fights against all kinds of opponents. This is how he gets his instinct before he meets anyone. */
public final class Sparring {
    private static final int GROUNDS = 256;
    private final Ground[] grounds = new Ground[GROUNDS];
    private final Ground[] hiding = new Ground[GROUNDS];

    public Sparring(Random random) {
        for (int i = 0; i < GROUNDS; i++) {
            this.grounds[i] = i % 4 == 0 ? Ground.flat() : Ground.random(random, random.nextDouble());
            this.hiding[i] = Ground.random(random, 0.5 + random.nextDouble());
        }
    }

    public Ground ground(Random random) {
        return this.grounds[random.nextInt(GROUNDS)];
    }

    /** A place with something to hide behind, which matters as soon as somebody has a gun. */
    Ground cover(Random random) {
        return random.nextInt(5) == 0 ? this.ground(random) : this.hiding[random.nextInt(GROUNDS)];
    }

    /** How quick and steady he is. This varies, because it depends on the difficulty and his experience. */
    public static int prepareHimself(Fight fight, Random random) {
        prepare(fight.me, random);
        fight.courage = fight.me.courage;
        return fight.me.delay;
    }

    private static void prepare(Body body, Random random) {
        // From clumsy to excellent. The three belong together, but not strictly.
        float skill = random.nextFloat();
        body.aim.speed = 12.0F + skill * 28.0F + random.nextFloat() * 10.0F;
        body.aim.jitter = 0.5F + (1.0F - skill) * 6.0F + random.nextFloat() * 1.5F;
        body.courage = 0.6F + random.nextFloat() * 1.0F;
        if (random.nextInt(4) == 0) {
            body.state.health = 6.0F + random.nextFloat() * 14.0F;
        }
        body.delay = Math.round(2.0F + (1.0F - skill) * 5.0F + random.nextFloat() * 2.0F);
    }

    public static void applyStyle(Body body, Style style) {
        body.aim.speed = style.turnSpeed;
        body.aim.jitter = style.jitter;
    }

    /** A duel against an imagined human, or against {@code network} if he should face himself. */
    public void duel(Dojo.Slot slot, Random random, boolean network) {
        Fight fight = slot.fight;
        fight.prepare(this.ground(random), true);
        double level = random.nextDouble();
        Bestiary.equip(fight.me.kit, level, random);
        Bestiary.equip(fight.rival.kit, random.nextInt(3) == 0 ? random.nextDouble() : level, random);
        fight.startRival(2.5 + random.nextDouble() * random.nextDouble() * 20.0);
        if (random.nextInt(5) == 0) {
            fight.rival.state.health = 8.0F + random.nextFloat() * 12.0F;
        }
        int delay = prepareHimself(fight, random);
        Style style = Style.random(random);
        slot.network = network;
        fight.rival.tires = network;
        slot.knowledge = null;
        slot.human.start(style, random);
        applyStyle(fight.rival, style);
        fight.limit = 900;
        fight.begin(delay, network ? 2 + random.nextInt(4) : style.delay);
    }

    /** One to four mobs. */
    public void mobs(Dojo.Slot slot, Random random) {
        Fight fight = slot.fight;
        fight.prepare(this.ground(random), false);
        Bestiary.equip(fight.me.kit, random.nextDouble(), random);
        if (random.nextInt(4) == 0) {
            Bestiary.arm(fight.me.kit, random);
            takeUp(fight.me, random);
        }
        slot.network = false;
        Traits traits = Bestiary.random(random);
        fight.addMob(traits, 3.0 + random.nextDouble() * 12.0);
        if (!traits.boss && random.nextInt(3) == 0) {
            int more = 1 + random.nextInt(3);
            for (int i = 0; i < more; i++) {
                Traits other = random.nextBoolean() ? traits : Bestiary.random(random);
                fight.addMob(other.boss ? traits : other, 3.0 + random.nextDouble() * 12.0);
            }
        }
        slot.knowledge = fight.mobCount == 1 && random.nextBoolean() ? Bestiary.guess(traits, random) : null;
        fight.limit = traits.boss ? 1200 : 700;
        fight.begin(prepareHimself(fight, random), 3);
    }

    /** A duel in which at least one of the two has a gun. */
    public void guns(Dojo.Slot slot, Random random, boolean network) {
        Fight fight = slot.fight;
        fight.prepare(this.cover(random), true);
        double level = random.nextDouble();
        Bestiary.equip(fight.me.kit, level, random);
        Bestiary.equip(fight.rival.kit, random.nextInt(3) == 0 ? random.nextDouble() : level, random);
        int who = random.nextInt(10);
        if (who < 8) {
            Bestiary.arm(fight.me.kit, random);
        }
        if (who < 6 || who >= 8) {
            Bestiary.arm(fight.rival.kit, random);
        }
        fight.startRival(3.0 + random.nextDouble() * random.nextDouble() * 42.0);
        if (random.nextInt(5) == 0) {
            fight.rival.state.health = 8.0F + random.nextFloat() * 12.0F;
        }
        takeUp(fight.me, random);
        takeUp(fight.rival, random);
        int delay = prepareHimself(fight, random);
        Style style = Style.random(random);
        slot.network = network;
        fight.rival.tires = network;
        slot.knowledge = null;
        slot.human.start(style, random);
        applyStyle(fight.rival, style);
        fight.limit = 900;
        fight.begin(delay, network ? 2 + random.nextInt(4) : style.delay);
    }

    /** Usually the gun is in his hands already, and not always full. */
    static void takeUp(Body body, Random random) {
        if (body.kit.gun.exists()) {
            body.state.held = random.nextInt(4) == 0 ? FighterState.SWORD : FighterState.GUN;
            body.state.loaded = random.nextInt(4) == 0 ? 1 + random.nextInt(body.kit.gun.magazine) : body.kit.gun.magazine;
        }
    }

    /** Two to four of them together against a boss or a horde. All of them learn. */
    public void together(Dojo.Slot slot, Random random) {
        Fight fight = slot.fight;
        fight.prepare(random.nextInt(3) == 0 ? this.cover(random) : this.ground(random), false);
        slot.network = false;
        int count = 2 + random.nextInt(3);
        double level = random.nextDouble();
        boolean guns = random.nextInt(3) == 0;
        this.outfit(fight.me, level, guns, random);
        for (int i = 1; i < count; i++) {
            Body friend = fight.join(0, fight.me, 1.5 + random.nextDouble() * 6.0);
            this.outfit(friend, level, guns, random);
            slot.learns(friend);
        }
        Traits traits = Bestiary.random(random);
        for (int i = 0; i < 4 && !traits.boss && random.nextInt(5) > 0; i++) {
            traits = Bestiary.random(random);
        }
        if (traits.boss) {
            traits.maxHealth *= 0.7F + count * 0.3F;
            fight.addMob(traits, 4.0 + random.nextDouble() * 12.0);
        }
        int more = traits.boss ? random.nextInt(4) == 0 ? 1 + random.nextInt(3) : 0 : 2 + random.nextInt(5);
        for (int i = 0; i < more; i++) {
            Traits other = traits.boss || random.nextBoolean() ? Bestiary.random(random) : traits;
            if (!other.boss) {
                fight.addMob(other, 4.0 + random.nextDouble() * 12.0);
            }
        }
        if (fight.mobCount == 0) {
            fight.addMob(traits, 6.0);
        }
        slot.knowledge = null;
        fight.limit = traits.boss ? 1200 : 800;
        fight.courage = fight.me.courage;
        fight.begin();
    }

    /** Team against team, or everybody against everybody. Often the others learn as well, so he fights against himself. */
    public void battle(Dojo.Slot slot, Random random, boolean guns) {
        Fight fight = slot.fight;
        fight.prepare(guns ? this.cover(random) : this.ground(random), false);
        slot.network = false;
        slot.knowledge = null;
        double level = random.nextDouble();
        boolean alone = random.nextInt(5) == 0;
        int ours = alone ? 1 : 1 + random.nextInt(3);
        int theirs = alone ? 2 + random.nextInt(3) : random.nextInt(3) == 0 ? 1 + random.nextInt(3) : ours;
        if (ours + theirs < 3) {
            theirs = 2;
        }
        boolean scripted = random.nextInt(2) == 0;
        this.outfit(fight.me, level, guns, random);
        for (int i = 1; i < ours; i++) {
            Body friend = fight.join(0, fight.me, 1.5 + random.nextDouble() * 5.0);
            this.outfit(friend, level, guns, random);
            slot.learns(friend);
        }
        Body first = null;
        for (int i = 0; i < theirs; i++) {
            Body foe = first == null || alone ? fight.join(alone ? 1 + i : 1, fight.me, 5.0 + random.nextDouble() * (guns ? 25.0 : 12.0))
                    : fight.join(1, first, 1.5 + random.nextDouble() * 5.0);
            first = first == null ? foe : first;
            this.outfit(foe, random.nextInt(3) == 0 ? random.nextDouble() : level, guns, random);
            if (scripted || !slot.learns(foe)) {
                Style style = Style.random(random);
                foe.human = true;
                foe.tires = false;
                foe.delay = style.delay;
                slot.humans[foe.index].start(style, random);
                applyStyle(foe, style);
            }
        }
        fight.limit = 1000;
        fight.courage = fight.me.courage;
        fight.begin();
    }

    private void outfit(Body body, double level, boolean guns, Random random) {
        Bestiary.equip(body.kit, level, random);
        if (guns && random.nextInt(6) > 0) {
            Bestiary.arm(body.kit, random);
        }
        prepare(body, random);
        takeUp(body, random);
    }
}

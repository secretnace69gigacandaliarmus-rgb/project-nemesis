package com.projectnemesis.brain.dream;

import com.projectnemesis.brain.fight.Bestiary;
import com.projectnemesis.brain.fight.Body;
import com.projectnemesis.brain.fight.Fight;
import com.projectnemesis.brain.fight.Ground;
import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.brain.fight.Traits;

import java.util.Random;

/** Sets up fights against all kinds of opponents. This is how he gets his instinct before he meets anyone. */
public final class Sparring {
    private static final int GROUNDS = 256;
    private final Ground[] grounds = new Ground[GROUNDS];

    public Sparring(Random random) {
        for (int i = 0; i < GROUNDS; i++) {
            this.grounds[i] = i % 4 == 0 ? Ground.flat() : Ground.random(random, random.nextDouble());
        }
    }

    public Ground ground(Random random) {
        return this.grounds[random.nextInt(GROUNDS)];
    }

    /** How quick and steady he is. This varies, because it depends on the difficulty and his experience. */
    public static int prepareHimself(Fight fight, Random random) {
        // From clumsy to excellent. The three belong together, but not strictly.
        float skill = random.nextFloat();
        fight.me.aim.speed = 12.0F + skill * 28.0F + random.nextFloat() * 10.0F;
        fight.me.aim.jitter = 0.5F + (1.0F - skill) * 6.0F + random.nextFloat() * 1.5F;
        fight.courage = 0.6F + random.nextFloat() * 1.0F;
        if (random.nextInt(4) == 0) {
            fight.me.state.health = 6.0F + random.nextFloat() * 14.0F;
        }
        return Math.round(2.0F + (1.0F - skill) * 5.0F + random.nextFloat() * 2.0F);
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
}

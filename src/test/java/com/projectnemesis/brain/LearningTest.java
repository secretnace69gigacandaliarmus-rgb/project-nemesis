package com.projectnemesis.brain;

import com.projectnemesis.brain.dream.Dream;
import com.projectnemesis.brain.dream.Mirror;
import com.projectnemesis.brain.dream.Policy;
import com.projectnemesis.brain.dream.RealOpponent;
import com.projectnemesis.brain.dream.Reality;
import com.projectnemesis.brain.dream.Records;
import com.projectnemesis.brain.dream.Returns;
import com.projectnemesis.brain.fight.Choice;
import com.projectnemesis.brain.fight.Kit;
import com.projectnemesis.brain.fight.Senses;
import com.projectnemesis.brain.fight.Traits;
import com.projectnemesis.brain.net.Cortex;
import com.projectnemesis.brain.net.Region;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Rewards, learning from them, and the instinct that ships with the mod. */
class LearningTest {
    @Test
    void rewardsCountForTheDecisionsBeforeThem() {
        float[] rewards = {0, 0, 1};
        boolean[] over = {false, false, true};
        float[] advantages = new float[3];
        float[] results = new float[3];
        Returns.compute(rewards, over, new float[4], 3, 1, advantages, results);
        assertEquals(1.0F, results[2], 1.0E-6F);
        assertTrue(results[0] > 0.8F && results[0] < results[1] && results[1] < results[2]);
    }

    @Test
    void rewardsOfTheNextFightDoNotLeakIntoTheLastOne() {
        float[] results = new float[2];
        Returns.compute(new float[]{0, 5}, new boolean[]{true, true}, new float[3], 2, 1, new float[2], results);
        assertEquals(0.0F, results[0]);
    }

    @Test
    void goodResultsMakeADecisionMoreLikely() {
        float[] out = new float[Policy.SIZE];
        float[] d = new float[Policy.SIZE];
        Policy.learn(out, 0, d, 0, 0x1FFF, 3, 0x7F, 2, 1, 1, (float) (Math.log(1 / 13.0) + Math.log(0.5) + Math.log(1 / 7.0)),
                1.0F, 0.0F, 0.0F, 0.5F, 0.2F, 1.0F, new float[32]);
        // A negative slope means that the value goes up in the next step
        assertTrue(d[Policy.MOVE + 2] < 0 && d[Policy.MOVE + 3] > 0);
        assertTrue(d[Policy.JUMP + 1] < 0 && d[Policy.HAND + 1] < 0);
    }

    @Test
    void holdsOnToWhatWorked() {
        Random random = new Random(2);
        float[] old = new float[Policy.SIZE];
        float[] now = new float[Policy.SIZE];
        for (int i = 0; i < Policy.SIZE; i++) {
            old[i] = (float) random.nextGaussian();
            now[i] = (float) random.nextGaussian() * 2.0F;
        }
        int moves = 0b1011011011011;
        float[] wanted = new float[16];
        Policy.shares(old, 0, 0, moves, wanted);
        for (int step = 0; step < 3000; step++) {
            float[] d = new float[Policy.SIZE];
            Policy.stay(now, 0, old, 0, d, 0, moves, 3, 0x7F, 1.0F, new float[32], new float[32]);
            for (int i = 0; i < Policy.SIZE; i++) {
                now[i] -= d[i];
            }
        }
        float[] reached = new float[16];
        Policy.shares(now, 0, 0, moves, reached);
        assertArrayEquals(wanted, reached, 0.01F);
        // The expectation is learned from the results alone
        float[] d = new float[Policy.SIZE];
        Policy.stay(now, 0, old, 0, d, 0, moves, 3, 0x7F, 1.0F, new float[32], new float[32]);
        assertEquals(0.0F, d[Policy.VALUE]);
    }

    @Test
    void neverChoosesTheImpossible() {
        Random random = new Random(1);
        float[] out = new float[Policy.SIZE];
        out[Policy.MOVE + 5] = 50;
        Choice choice = new Choice();
        for (int i = 0; i < 200; i++) {
            Policy.sample(out, 0, 0b11, 1, 0b101, 1, random, choice);
            assertTrue(choice.move < 2 && choice.jump == 0 && (choice.hand == 0 || choice.hand == 2));
        }
    }

    @Test
    void theInstinctIsCompleteAndGetsBetterAgainstOneOpponent() {
        Instinct instinct = Instinct.get();
        assertTrue(instinct.size() > 2_000_000);
        Kit kit = new Kit();
        kit.swordDamage = 6;
        kit.swordSpeed = 1.6F;
        Traits brute = new Traits();
        brute.maxHealth = 50;
        brute.speed = 0.2F;
        brute.meleeDamage = 13;
        brute.meleeReach = 1.0F;
        brute.meleeInterval = 20;
        Dream dream = new Dream(instinct.cortex, instinct.mob, null, null, RealOpponent.mob(kit, 30, 2, 4, 1, brute, 1, 5), 5);
        dream.run(6000, () -> false);
        assertTrue(dream.fights() > 20 && dream.decisions() >= 6000);
        float changed = 0;
        for (int i = 0; i < 1000; i++) {
            changed += Math.abs(dream.learned().output.weights[i] - instinct.mob.output.weights[i]);
        }
        assertTrue(changed > 0, "Nothing was learned");
    }

    @Test
    void staysAsHeWasIfPracticeDidNotHelp() {
        Dreamer.Result worse = new Dreamer.Result(null, 1500, 0.81F, 0.7F, null, null, 1.0F);
        assertTrue(!worse.helped());
        assertEquals(0.81F, worse.chance(), "He still has the chance he had before");
        Dreamer.Result better = new Dreamer.Result(null, 1500, 0.4F, 0.7F, null, null, 1.0F);
        assertTrue(better.helped());
        assertEquals(0.7F, better.chance());
    }

    /** Somebody who always does the same thing should be easy to predict. */
    @Test
    void anImaginedBossBecomesAsDangerousAsTheRealOne() {
        Instinct instinct = Instinct.get();
        Kit kit = new Kit();
        kit.armor = 15;
        kit.swordDamage = 6;
        kit.swordSpeed = 1.6F;
        Traits brute = new Traits();
        brute.maxHealth = 80;
        brute.meleeDamage = 7;
        brute.meleeReach = 1.2F;
        brute.meleeInterval = 20;
        brute.speed = 0.14F;
        RealOpponent opponent = RealOpponent.mob(kit, 25, 3, 6, 1, brute, 1, 5);
        Reality reality = new Reality(instinct.cortex, instinct.mob, null, null, opponent, 1.4F, new Random(3), () -> false);
        float imagined = reality.danger();
        reality.match(imagined * 4.0F, 20);
        assertTrue(opponent.toughness() > 1.2F, "It is as weak as before: " + opponent.toughness());
        float now = reality.danger();
        assertTrue(now > imagined * 1.3F, "He took " + imagined + " and now takes " + now);
    }

    @Test
    void copiesWhatItSees() {
        Instinct instinct = Instinct.get();
        Records records = new Records(600);
        Random random = new Random(2);
        float[] view = new float[Senses.SIZE];
        for (int i = 0; i < 600; i++) {
            for (int j = 0; j < view.length; j++) {
                view[j] = random.nextInt(4) == 0 ? random.nextFloat() : 0;
            }
            boolean near = random.nextBoolean();
            view[60] = near ? 1 : -1;
            records.add(view, 0, 0x1FFF, 3, 0x7F, near ? 2 : 10, 0, near ? 1 : 0);
        }
        Mirror mirror = Mirror.learn(instinct.cortex, instinct.human, records, random, () -> false);
        assertTrue(mirror.after < mirror.before * 0.5F, mirror.before + " -> " + mirror.after);
    }

    @Test
    void momentsSurviveSavingAndTheOldestGoFirst() throws IOException {
        Records records = new Records(10);
        float[] view = new float[Senses.SIZE];
        for (int i = 0; i < 25; i++) {
            view[0] = i;
            records.add(view, 0, 7, 1, 3, i % 3, 0, 1);
        }
        assertEquals(10, records.size());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        records.write(new DataOutputStream(bytes));
        Records loaded = Records.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())), 6);
        assertEquals(6, loaded.size());
        assertEquals(25, loaded.total());
        float oldest = Float.MAX_VALUE;
        for (int i = 0; i < 6; i++) {
            loaded.view(i, view, 0);
            oldest = Math.min(oldest, view[0]);
        }
        assertEquals(19.0F, oldest);
    }

    @Test
    void aDamagedBrainFileIsNoticed() throws IOException {
        Instinct small = new Instinct(new Cortex(Senses.SIZE), Instinct.emptyRegion(), Instinct.emptyRegion(), Instinct.emptyRegion());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        small.write(bytes);
        byte[] data = bytes.toByteArray();
        assertArrayEquals(small.player.hidden.weights, Instinct.read(new ByteArrayInputStream(data)).player.hidden.weights);
        data[data.length / 2] ^= 1;
        assertThrows(IOException.class, () -> Instinct.read(new ByteArrayInputStream(data)));
        assertEquals(Region.HIDDEN, small.player.hidden.out);
    }
}

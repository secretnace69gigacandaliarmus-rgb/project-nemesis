package com.projectnemesis.brain;

import com.projectnemesis.brain.fight.Bestiary;
import com.projectnemesis.brain.fight.Body;
import com.projectnemesis.brain.fight.Fight;
import com.projectnemesis.brain.fight.FighterState;
import com.projectnemesis.brain.fight.Focus;
import com.projectnemesis.brain.fight.Ground;
import com.projectnemesis.brain.fight.Hand;
import com.projectnemesis.brain.fight.Kit;
import com.projectnemesis.brain.fight.Mob;
import com.projectnemesis.brain.fight.Move;
import com.projectnemesis.brain.fight.Rules;
import com.projectnemesis.brain.fight.Senses;
import com.projectnemesis.brain.fight.Situation;
import com.projectnemesis.brain.fight.Steering;
import com.projectnemesis.brain.fight.Surroundings;
import com.projectnemesis.brain.fight.Traits;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The fights in his head have to follow the rules of the real game, otherwise he learns the wrong things. */
class FightTest {
    /** Two players on flat ground, facing each other along the z axis. */
    private static Fight duel(double distance) {
        Fight fight = new Fight(1);
        fight.prepare(Ground.flat(), true);
        fight.me.kit.set(new Kit());
        fight.rival.kit.set(new Kit());
        fight.startRival(5);
        fight.rival.state.x = fight.me.state.x;
        fight.rival.state.y = fight.me.state.y;
        fight.rival.state.z = fight.me.state.z + distance;
        fight.me.state.yaw = 0;
        fight.rival.state.yaw = -180;
        fight.me.aim.jitter = 0;
        fight.rival.aim.jitter = 0;
        fight.limit = 1_000_000;
        fight.begin(0, 0);
        return fight;
    }

    @ParameterizedTest(name = "move {0}, jumping {1}: {2} blocks per second")
    @CsvSource({"1, 0, 4.317", "2, 0, 5.612", "2, 1, 7.127", "10, 0, 4.317"})
    void movesAsFastAsAPlayer(int move, int jump, double speed) {
        Fight fight = duel(5000);
        for (int i = 0; i < 40; i++) {
            fight.me.choice.set(move, jump, Hand.NOTHING);
            fight.advance();
        }
        double start = fight.me.state.z;
        for (int i = 0; i < 100; i++) {
            fight.me.choice.set(move, jump, Hand.NOTHING);
            fight.advance();
        }
        assertEquals(speed, Math.abs(fight.me.state.z - start) / 10.0, 0.05);
    }

    @ParameterizedTest(name = "{0} damage, {1} armor, {2} toughness -> {3}")
    @CsvSource({"7, 20, 8, 1.89", "7, 0, 0, 7", "8, 20, 12, 2.112", "10, 15, 0, 6"})
    void armorProtectsAsInTheGame(float damage, float armor, float toughness, float taken) {
        assertEquals(taken, Rules.afterArmor(damage, armor, toughness), 0.02F);
    }

    @Test
    void hitsOnlyWithinThreeBlocks() {
        for (double distance : new double[]{2.0, 3.0, 3.25, 3.4, 4.0}) {
            Fight fight = duel(distance);
            fight.me.choice.set(Move.STAND, 0, Hand.STRIKE);
            for (int i = 0; i < 10; i++) {
                fight.advance();
            }
            // The hitbox begins 0.3 blocks before the center
            assertEquals(distance - 0.3 <= 3.0, fight.dealt > 0.0F, "distance " + distance);
        }
    }

    @Test
    void aShieldStopsHitsFromTheFrontAndAnAxeBreaksIt() {
        Fight fight = duel(2);
        fight.rival.kit.shield = true;
        fight.rival.choice.set(Move.STAND, 0, Hand.SHIELD);
        for (int i = 0; i < 4; i++) {
            fight.advance();
        }
        fight.me.choice.set(Move.STAND, 0, Hand.STRIKE);
        for (int i = 0; i < 10; i++) {
            fight.advance();
        }
        assertEquals(0.0F, fight.dealt);
        fight.me.kit.axeDamage = 9;
        fight.me.choice.set(Move.STAND, 0, Hand.AXE);
        for (int i = 0; i < 4 && fight.rival.state.shieldLock == 0; i++) {
            fight.advance();
        }
        assertTrue(fight.rival.state.shieldLock > 0);
    }

    @Test
    void neverWalksIntoLavaOnPurpose() {
        Ground ground = Ground.flat();
        for (int z = 0; z < Ground.SIZE; z++) {
            ground.set(10, z, -1, true);
        }
        Surroundings around = new Surroundings();
        ground.look(8.5, 0, 8.5, 1, 0, around);
        assertTrue(around.drop[0] < 1.5F, "lava ahead: " + around.drop[0]);
        assertEquals(Surroundings.VIEW, around.drop[4]);
        Situation s = new Situation();
        s.around.set(around);
        s.findOptions();
        assertFalse(s.canMove(Move.SPRINT));
        assertTrue(s.canMove(Move.BACK));
    }

    @Test
    void runsAwayWhereThereIsRoom() {
        Surroundings around = new Surroundings();
        assertEquals(4, Steering.escape(around));
        around.clear[4] = 1.0F;
        around.clear[3] = 1.0F;
        assertEquals(5, Steering.escape(around));
    }

    @Test
    void unknownIsNotTheSameAsZero() {
        Situation a = new Situation();
        a.traits.meleeDamage = Traits.UNKNOWN;
        Situation b = new Situation();
        b.traits.meleeDamage = 0.0F;
        float[] x = new float[Senses.SIZE];
        float[] y = new float[Senses.SIZE];
        Senses.write(a, x, 0);
        Senses.write(b, y, 0);
        assertFalse(java.util.Arrays.equals(x, y));
    }

    /** A rifle against somebody who stands still in the open. */
    private static Fight shootout(double distance, float armor) {
        Fight fight = duel(distance);
        fight.me.kit.gun.damage = 6;
        fight.me.kit.gun.pierce = 0.2F;
        fight.me.kit.bullets = 60;
        fight.me.state.held = FighterState.GUN;
        fight.me.state.loaded = 30;
        fight.rival.kit.armor = armor;
        fight.begin(0, 0);
        return fight;
    }

    @Test
    void aGunNeedsBulletsAndTimeToReload() {
        Fight fight = shootout(12, 0);
        fight.rival.state.maxHealth = 10_000;
        fight.rival.state.health = 10_000;
        fight.me.choice.set(Move.STAND, 0, Hand.SHOOT);
        int until = 0;
        while (fight.me.state.loaded > 0 && until++ < 200) {
            fight.advance();
        }
        assertEquals(30, fight.me.fired, "Every bullet comes out once");
        float dealt = fight.dealt;
        assertTrue(dealt > 60.0F, "Most of them should hit somebody who stands still, but the damage was only " + dealt);
        for (int i = 0; i < 10; i++) {
            fight.advance();
        }
        assertEquals(FighterState.RELOADING, fight.me.state.using);
        assertEquals(30, fight.me.fired, "Nobody shoots while he reloads");
        for (int i = 0; i < 40; i++) {
            fight.advance();
        }
        assertTrue(fight.me.fired > 30 && fight.me.kit.bullets == 30, "He goes on with a new magazine");
    }

    @Test
    void armorStopsBulletsButNotAllOfThem() {
        float[] health = new float[2];
        for (int i = 0; i < 2; i++) {
            Fight fight = shootout(8, i * 20);
            fight.rival.state.maxHealth = 10_000;
            fight.rival.state.health = 10_000;
            fight.me.choice.set(Move.STAND, 0, Hand.SHOOT);
            for (int j = 0; j < 30; j++) {
                fight.advance();
            }
            health[i] = fight.dealt / fight.me.fired;
        }
        assertTrue(health[1] < health[0] * 0.7F && health[1] > health[0] * 0.15F, health[0] + " without and " + health[1] + " with armor");
    }

    @Test
    void nobodyShootsThroughHisFriend() {
        assertTrue(Focus.inLine(0, 0, 10, 0, 5, 0.3));
        assertFalse(Focus.inLine(0, 0, 10, 0, 5, 2));
        assertFalse(Focus.inLine(0, 0, 10, 0, -2, 0), "He stands behind him");
        assertFalse(Focus.inLine(0, 0, 10, 0, 14, 0), "He stands behind the target");
    }

    /** Whole teams, everybody presses random keys. Nobody may ever hurt a friend with his sword or his gun. */
    @Test
    void teamsFightUntilOneIsLeft() {
        Random random = new Random(5);
        int decided = 0;
        for (int i = 0; i < 40; i++) {
            Fight fight = new Fight(random.nextLong());
            fight.prepare(Ground.random(random, random.nextDouble()), false);
            Bestiary.equip(fight.me.kit, random.nextDouble(), random);
            for (int j = 0; j < 5; j++) {
                Body body = fight.join(j % 2, fight.me, 3 + random.nextDouble() * 8);
                Bestiary.equip(body.kit, random.nextDouble(), random);
                if (j % 3 == 0) {
                    Bestiary.arm(body.kit, random);
                }
            }
            fight.limit = 1200;
            fight.begin();
            Situation s = new Situation();
            while (!fight.over) {
                for (int j = 0; j < fight.bodyCount; j++) {
                    Body body = fight.bodies[j];
                    if (!body.dead()) {
                        fight.situation(body, s, null);
                        assertTrue(((Body) fight.targetOf(body)).team != body.team || fight.targetOf(body).dead(), "He fights a friend");
                        body.choice.set(random.nextInt(4) == 0 ? random.nextInt(Move.COUNT) : Move.SPRINT, random.nextInt(2), random.nextInt(Hand.COUNT));
                    }
                }
                assertTrue(Float.isFinite(fight.advance()));
            }
            decided += fight.won || fight.lost ? 1 : 0;
        }
        assertTrue(decided > 5, "Only " + decided + " of 40 fights had a winner");
    }

    @Test
    void everyInventedFightEndsWithoutBrokenNumbers() {
        Random random = new Random(11);
        float[] view = new float[Senses.SIZE];
        for (int i = 0; i < 150; i++) {
            Fight fight = new Fight(random.nextLong());
            fight.prepare(Ground.random(random, random.nextDouble()), false);
            Bestiary.equip(fight.me.kit, random.nextDouble(), random);
            for (int j = 0; j <= random.nextInt(4); j++) {
                fight.addMob(Bestiary.random(random), 3 + random.nextDouble() * 10);
            }
            fight.begin(3, 3);
            Situation s = new Situation();
            while (!fight.over) {
                fight.situation(s, null);
                Senses.write(s, view, 0);
                for (float value : view) {
                    assertTrue(Float.isFinite(value));
                }
                fight.me.choice.set(random.nextInt(Move.COUNT), random.nextInt(2), random.nextInt(Hand.COUNT));
                assertTrue(Float.isFinite(fight.advance()));
            }
            assertTrue(fight.time <= fight.limit);
        }
    }

    /** In the game nobody stands inside of somebody else, and whoever practices with that would learn tricks that do not exist. */
    @Test
    void aMonsterDoesNotStandInsideOfHim() {
        for (boolean irregular : new boolean[]{false, true}) {
            Random random = new Random(5);
            Fight fight = new Fight(5);
            fight.prepare(Ground.flat(), false);
            Traits ravager = new Traits();
            ravager.width = 1.95F;
            ravager.height = 2.2F;
            ravager.maxHealth = 100.0F;
            ravager.speed = 0.25F;
            ravager.meleeDamage = 0.5F;
            ravager.meleeReach = 2.5F;
            ravager.meleeInterval = 30.0F;
            Mob mob = fight.addMob(ravager, 6.0);
            if (irregular) {
                mob.unpredictable(random);
            }
            fight.limit = 400;
            fight.begin(3, 3);
            double closest = 100.0;
            double sum = 0.0;
            int counted = 0;
            while (!fight.over) {
                fight.me.choice.set(Move.STAND, 0, Hand.SHIELD);
                fight.advance();
                double range = Math.hypot(mob.state.x - fight.me.state.x, mob.state.z - fight.me.state.z);
                closest = Math.min(closest, range);
                if (fight.time > 100) {
                    sum += range;
                    counted++;
                }
            }
            assertTrue(closest > 1.0, "It came as close as " + closest);
            assertTrue(sum / counted > 1.0 && sum / counted < 5.0, "It is " + sum / counted + " blocks away on average");
        }
    }
}

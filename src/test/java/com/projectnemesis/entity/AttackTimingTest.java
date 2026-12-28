package com.projectnemesis.entity;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AttackTimingTest {
    @ParameterizedTest(name = "{0} attacks per second, recovery {1} -> {2} ticks")
    @CsvSource({
            "1.6, 1.0, 16",  // a sword as fast as a player, limited by the minimum
            "1.6, 1.6, 20",  // sword
            "0.9, 1.6, 36",  // iron axe
            "1.1, 1.6, 30",  // trident
            "4.0, 1.6, 16",  // fists, limited by the minimum
    })
    void weaponsHaveTheirOwnPace(double attacksPerSecond, double recovery, int expectedTicks) {
        assertEquals(expectedTicks, AttackTiming.intervalTicks(attacksPerSecond, recovery));
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0, -3.0, Double.NaN, Double.NEGATIVE_INFINITY, 1.0E-9})
    void brokenAttackSpeedsBecomeTheSlowestWeapon(double attacksPerSecond) {
        assertEquals(AttackTiming.MAX_INTERVAL_TICKS, AttackTiming.intervalTicks(attacksPerSecond, 1.6));
    }

    @Test
    void neverLeavesItsLimits() {
        for (double speed = 0.05; speed < 100.0; speed *= 1.1) {
            int ticks = AttackTiming.intervalTicks(speed, 1.6);
            assertTrue(ticks >= AttackTiming.MIN_INTERVAL_TICKS && ticks <= AttackTiming.MAX_INTERVAL_TICKS, speed + " -> " + ticks);
        }
    }
}

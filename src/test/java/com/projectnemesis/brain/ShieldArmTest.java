package com.projectnemesis.brain;

import com.projectnemesis.brain.dream.Dojo;
import com.projectnemesis.brain.dream.RealOpponent;
import com.projectnemesis.brain.fight.Fight;
import com.projectnemesis.brain.fight.Ground;
import com.projectnemesis.brain.fight.Hand;
import com.projectnemesis.brain.fight.Kit;
import com.projectnemesis.brain.fight.Move;
import com.projectnemesis.brain.fight.ShieldArm;
import com.projectnemesis.brain.fight.Situation;
import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.brain.fight.Traits;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Two who always hide behind their shields would never finish a fight. */
class ShieldArmTest {
    @Test
    void theShieldComesDownNowAndThen() {
        ShieldArm arm = new ShieldArm();
        int up = 0;
        for (int i = 0; i < 1000; i++) {
            boolean raised = !arm.tired();
            up += raised ? 1 : 0;
            arm.tick(raised);
        }
        assertTrue(up > 500 && up < 800, "He holds it up " + up / 10 + " % of the time");
    }

    @Test
    void underAttackItStaysUp() {
        ShieldArm arm = new ShieldArm();
        for (int i = 0; i < 1000; i++) {
            arm.tick(true);
            if (i % 12 == 0) {
                arm.caught();
            }
            assertFalse(arm.tired(), "tick " + i);
        }
    }

    @Test
    void aShortBreakIsNoTrickToHoldItForever() {
        ShieldArm arm = new ShieldArm();
        int longest = 0;
        int up = 0;
        for (int i = 0; i < 1000; i++) {
            // Lowers it for a single tick whenever he can
            boolean raised = !arm.tired() && i % 20 != 0;
            up = raised ? up + 1 : 0;
            longest = Math.max(longest, up);
            arm.tick(raised);
        }
        assertTrue(longest <= 30, "Up for " + longest + " ticks");
    }

    /** The rule is only there so that two of them finish their fight. */
    @Test
    void againstEverybodyElseTheShieldStaysUp() {
        Kit kit = new Kit();
        kit.shield = true;
        Traits zombie = new Traits();
        zombie.meleeDamage = 3.0F;
        Style style = new Style();
        for (int kind = 0; kind < 3; kind++) {
            RealOpponent opponent = kind == 0 ? RealOpponent.mob(kit, 30, 2, 4, 1, zombie, 1, 5) : RealOpponent.player(kit, 30, 2, 4, 1, kit, style, false, 5).kin(kind == 2);
            Dojo.Slot slot = new Dojo(1, 3, opponent).slots[0];
            assertEquals(kind == 2, slot.fight.me.tires, "kind " + kind);
            assertEquals(kind == 2, kind > 0 && slot.fight.rival.tires, "kind " + kind);
        }
    }

    @Test
    void onlyNemesisGetsTired() {
        Fight fight = new Fight(3);
        fight.prepare(Ground.flat(), true);
        fight.me.kit.set(new Kit());
        fight.rival.kit.set(new Kit());
        fight.me.kit.shield = fight.rival.kit.shield = true;
        fight.startRival(12);
        fight.limit = 10_000;
        fight.begin(3, 3);
        Situation mine = new Situation();
        Situation theirs = new Situation();
        int without = 0;
        for (int i = 0; i < 100; i++) {
            fight.situation(mine, null);
            fight.rivalSituation(theirs);
            without += mine.canDo(Hand.SHIELD) ? 0 : 1;
            assertTrue(theirs.canDo(Hand.SHIELD), "A human may hold it as long as he likes");
            fight.me.choice.set(Move.STAND, 0, mine.canDo(Hand.SHIELD) ? Hand.SHIELD : Hand.NOTHING);
            fight.rival.choice.set(Move.STAND, 0, Hand.SHIELD);
            fight.advance();
        }
        assertTrue(without > 15, "He never had to lower it");
        assertEquals(20.0F, fight.me.state.health);
    }
}

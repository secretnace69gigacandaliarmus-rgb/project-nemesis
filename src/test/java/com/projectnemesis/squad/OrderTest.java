package com.projectnemesis.squad;

import com.projectnemesis.rival.Rival;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Orders and who they are meant for. */
class OrderTest {
    private static final UUID SOMEBODY = UUID.fromString("00000000-0000-0000-0000-00000000002a");

    @Test
    void ordersSurviveSaving() {
        for (Duty duty : Duty.values()) {
            Order order = Order.about(duty, SOMEBODY, "Alex");
            assertEquals(order, Order.load(order.save()));
        }
        assertEquals(Order.HUNT, Order.load(Order.HUNT.save()));
        assertEquals(Order.HUNT, Order.load(new CompoundTag()), "Without anything they hunt, as always");
    }

    @Test
    void afterAnAttackTheyGoOnWithWhatTheyDidBefore() {
        Order guard = Order.about(Duty.GUARD, SOMEBODY, "Alex");
        Order first = Order.about(Duty.ATTACK, UUID.randomUUID(), "Zombie").after(guard);
        assertEquals(guard, first.next());
        Order second = Order.about(Duty.ATTACK, UUID.randomUUID(), "Wither").after(first);
        assertEquals(guard, second.next(), "Not back to the first target, which could be dead by now");
        assertEquals(guard, Order.load(second.save()).next());
        assertEquals(Order.HUNT, Order.about(Duty.ATTACK, SOMEBODY, "").next());
        assertNull(Order.of(Duty.BATTLE).after(guard).then(), "Only an attack ever ends");
    }

    @Test
    void differentTeamsHelpEachOtherAgainstTheSameTarget() {
        Order attack = Order.about(Duty.ATTACK, SOMEBODY, "Ender Dragon");
        assertTrue(attack.sameGoal(Order.about(Duty.ATTACK, SOMEBODY, "Ender Dragon")));
        assertFalse(attack.sameGoal(Order.about(Duty.ATTACK, UUID.randomUUID(), "Zombie")));
        assertFalse(Order.about(Duty.STEAL, SOMEBODY, "Chest").sameGoal(Order.about(Duty.STEAL, SOMEBODY, "Chest")), "Thieves of two teams are rivals");
        assertFalse(Order.of(Duty.BATTLE).sameGoal(Order.of(Duty.BATTLE)));
    }

    @Test
    void groupsSurviveBeingWrittenOnATool() {
        Rival rival = new Rival(SOMEBODY);
        rival.join(3);
        for (Group group : new Group[]{Group.ALL, Group.squad(3), Group.of(rival)}) {
            assertEquals(group, Group.read(group.write()));
            assertTrue(group.contains(rival));
        }
        assertFalse(Group.squad(4).contains(rival));
        assertFalse(Group.one(UUID.randomUUID()).contains(rival));
        for (String nonsense : new String[]{"", "team:", "team:x", "one:1", "something"}) {
            assertEquals(Group.ALL, Group.read(nonsense));
        }
    }

    @Test
    void rulesOfAGameCannotBeAbsurd() {
        Match.Rules rules = new Match.Rules(Match.Mode.SURVIVAL, 15, 0, false, Group.squad(2), "othermod:monster", true);
        assertEquals(rules, Match.Rules.load(rules.save()));
        CompoundTag tag = rules.save();
        tag.putInt("Minutes", -5);
        tag.putInt("Goal", 1_000_000);
        Match.Rules repaired = Match.Rules.load(tag);
        assertEquals(0, repaired.minutes());
        assertEquals(1000, repaired.goal());
    }
}

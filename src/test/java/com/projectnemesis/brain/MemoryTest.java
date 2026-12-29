package com.projectnemesis.brain;

import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.brain.fight.Traits;
import com.projectnemesis.brain.memory.BrainFiles;
import com.projectnemesis.brain.memory.Confidence;
import com.projectnemesis.brain.memory.Danger;
import com.projectnemesis.brain.memory.Habit;
import com.projectnemesis.brain.memory.Knowledge;
import com.projectnemesis.brain.memory.MobProfile;
import com.projectnemesis.brain.memory.PlayerProfile;
import com.projectnemesis.brain.plan.Approach;
import com.projectnemesis.brain.plan.Personality;
import com.projectnemesis.brain.plan.Strategist;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What he remembers about players and mobs, and that nothing of it gets lost or mixed up. */
class MemoryTest {
    @Test
    void confidenceGrowsWithObservations() {
        assertEquals(Confidence.UNKNOWN, Confidence.of(4, 4, 0.5));
        assertEquals(Confidence.LIKELY, Confidence.of(8, 8, 0.2));
        assertEquals(Confidence.WEAK, Confidence.of(4, 8, 0.5));
        assertEquals(Confidence.CONFIRMED, Confidence.of(90, 100, 0.5));
    }

    @Test
    void withoutObservationsHeExpectsWhatAnybodyWouldDo() {
        PlayerProfile profile = new PlayerProfile(UUID.randomUUID(), "Alex");
        assertEquals(Habit.SHIELD.usual, profile.rate(Habit.SHIELD), 1.0E-9);
        for (int i = 0; i < 200; i++) {
            profile.observe(Habit.SHIELD, true);
        }
        assertTrue(profile.rate(Habit.SHIELD) > 0.9);
        Style style = profile.style();
        assertTrue(style.turtle);
        // People change, and so does his opinion
        for (int i = 0; i < 6000; i++) {
            profile.observe(Habit.SHIELD, false);
        }
        assertTrue(profile.rate(Habit.SHIELD) < 0.1);
    }

    @Test
    void playersAreNeverMixedUp() {
        Knowledge knowledge = new Knowledge();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        knowledge.player(a, "Alex").wins = 3;
        knowledge.player(b, "Steve").losses = 2;
        Knowledge loaded = Knowledge.load(knowledge.save());
        assertEquals(3, loaded.knownPlayer(a).wins);
        assertEquals(0, loaded.knownPlayer(b).wins);
        assertEquals(2, loaded.knownPlayer(b).losses);
        assertEquals("Steve", loaded.knownPlayer(b).name);
    }

    @Test
    void remembersHowDangerousSomebodyReallyWas() {
        Knowledge knowledge = new Knowledge();
        PlayerProfile player = knowledge.player(UUID.randomUUID(), "Alex");
        assertEquals(Danger.UNKNOWN, player.danger.ratio(), "He cannot know that before the first fight");
        for (int i = 0; i < 3; i++) {
            player.fought(-1, 6.0F, 20.0F, i);
        }
        float worst = player.danger.ratio();
        assertTrue(worst > 2.0F, "This player is better than he: " + worst);
        assertEquals(worst, Knowledge.load(knowledge.save()).knownPlayer(player.id).danger.ratio());
        assertEquals(3, player.losses);
        for (int i = 0; i < 6; i++) {
            player.fought(1, 20.0F, 4.0F, i);
        }
        assertTrue(player.danger.ratio() < 0.6F, "The latest fights count most: " + player.danger.ratio());
    }

    @Test
    void remembersGunsWithAllTheirNumbers() {
        Knowledge knowledge = new Knowledge();
        PlayerProfile player = knowledge.player(UUID.randomUUID(), "Alex");
        player.kitKnown = true;
        player.guns = true;
        player.kit.gun.damage = 9.5F;
        player.kit.gun.magazine = 17;
        player.kit.bullets = 51;
        PlayerProfile loaded = Knowledge.load(knowledge.save()).knownPlayer(player.id);
        assertTrue(loaded.guns && loaded.kit.gun.exists());
        assertEquals(9.5F, loaded.kit.gun.damage);
        assertEquals(17, loaded.kit.gun.magazine);
        assertEquals(51, loaded.kit.bullets);
    }

    /** What version 1.0 has practiced does not fit into the larger brain, but what it knows does. */
    @Test
    void aLargerBrainKeepsWhatItKnowsAndPracticesAgain() {
        Knowledge knowledge = new Knowledge();
        PlayerProfile player = knowledge.player(UUID.randomUUID(), "Alex");
        player.fights = 6;
        player.dreams = 1500;
        player.chance = 0.8F;
        CompoundTag tag = knowledge.save();
        assertFalse(Knowledge.load(tag).outgrown);
        assertEquals(1500, Knowledge.load(tag).knownPlayer(player.id).dreams);
        tag.putInt("DataVersion", 1);
        Knowledge old = Knowledge.load(tag);
        assertTrue(old.outgrown);
        assertEquals(6, old.knownPlayer(player.id).fights);
        assertEquals(0, old.knownPlayer(player.id).dreams);
        assertTrue(old.knownPlayer(player.id).chance < 0.0F);
    }

    @Test
    void bossProfilesSurviveSaving() {
        Knowledge knowledge = new Knowledge();
        MobProfile boss = knowledge.mob("othermod:ancient_giant");
        Traits look = new Traits();
        look.boss = true;
        look.maxHealth = 400;
        boss.firstLook(look);
        boss.sawHit(18, 2.4, true);
        boss.sawArea(9, 5, 120);
        boss.fights = 4;
        MobProfile loaded = Knowledge.load(knowledge.save()).knownMob("othermod:ancient_giant");
        assertEquals(400, loaded.traits.maxHealth);
        assertEquals(18, loaded.traits.meleeDamage);
        assertEquals(2.4F, loaded.traits.meleeReach);
        assertEquals(5.5F, loaded.traits.areaRadius);
        assertTrue(loaded.traits.boss);
        assertEquals(boss.confidence(), loaded.confidence());
    }

    @Test
    void aRoarIsNotABite() {
        Knowledge knowledge = new Knowledge();
        MobProfile ravager = knowledge.mob("minecraft:ravager");
        assertTrue(ravager.isBlow(true));
        assertFalse(ravager.isBlow(false), "It moves its head for every bite, so this was something else");
        assertFalse(Knowledge.load(knowledge.save()).knownMob("minecraft:ravager").isBlow(false), "He still knows that tomorrow");
        assertTrue(new MobProfile("minecraft:slime").isBlow(false), "Some hit without moving anything");
    }

    @Test
    void measuresAnUnknownMob() {
        MobProfile mob = new MobProfile("othermod:thing");
        mob.firstLook(new Traits());
        assertEquals(Traits.UNKNOWN, mob.traits.meleeDamage);
        for (int i = 0; i < 20; i++) {
            mob.sawHit(6, 0.5 + i * 0.05, false);
            mob.sawInterval(30);
            mob.sawSpeed(0.2);
        }
        assertEquals(6, mob.traits.meleeDamage, 0.01);
        assertEquals(1.45, mob.traits.meleeReach, 0.05);
        assertEquals(30, mob.traits.meleeInterval, 1);
        assertEquals(0.2, mob.traits.speed, 0.01);
        mob.sawShot(1.6, 12, 40);
        assertTrue(mob.traits.shotRange >= 12 && mob.traits.shotDamage < 0, "He knows that it shoots, but not how hard");
        mob.sawShotDamage(5);
        assertEquals(5, mob.traits.shotDamage);
    }

    @Test
    void damagedEntriesAreSkipped() {
        Knowledge knowledge = new Knowledge();
        UUID good = UUID.randomUUID();
        knowledge.player(good, "Alex").fights = 7;
        knowledge.experience = 50;
        CompoundTag tag = knowledge.save();
        CompoundTag broken = new CompoundTag();
        broken.putString("Name", "No id");
        tag.getList("Players", Tag.TAG_COMPOUND).add(broken);
        tag.putDouble("Dreams", Double.NaN);
        ListTag wrong = new ListTag();
        wrong.add(StringTag.valueOf("not a mob"));
        tag.put("Mobs", wrong);
        Knowledge loaded = Knowledge.load(tag);
        assertEquals(7, loaded.knownPlayer(good).fights);
        assertEquals(1, loaded.players().size());
        assertTrue(loaded.mobs().isEmpty());
        assertEquals(50, loaded.experience);
    }

    @Test
    void theLeastImportantIsForgottenFirst() {
        Knowledge knowledge = new Knowledge();
        for (int i = 0; i < 10; i++) {
            knowledge.mob("mod:mob_" + i).fights = i;
        }
        Collection<String> forgotten = knowledge.limit(5, 4);
        assertEquals(6, forgotten.size());
        assertNull(knowledge.knownMob("mod:mob_0"));
        assertNotNull(knowledge.knownMob("mod:mob_9"));
    }

    @Test
    void filesSurviveAndDamageIsNoticed(@TempDir Path folder) throws IOException {
        BrainFiles files = new BrainFiles(folder);
        CompoundTag tag = new CompoundTag();
        tag.putString("Hello", "world");
        files.writeTag("a/knowledge.dat", tag);
        assertEquals(tag, files.readTag("a/knowledge.dat"));
        Path file = folder.resolve("a/knowledge.dat");
        byte[] bytes = Files.readAllBytes(file);
        bytes[bytes.length - 3] ^= 0x55;
        Files.write(file, bytes);
        assertNull(files.readTag("a/knowledge.dat"));
        assertFalse(Files.exists(file), "The damaged file is still in the way");
        assertNull(files.readTag("missing.dat"));
    }

    @Test
    void prefersWhatHasWorkedButKeepsTrying() {
        PlayerProfile profile = new PlayerProfile(UUID.randomUUID(), "Alex");
        for (Personality personality : Personality.values()) {
            assertEquals(Approach.CHARGE, Strategist.choose(profile, personality, option -> true), "He hesitates at the first meeting");
        }
        for (int i = 0; i < 8; i++) {
            Strategist.learn(profile, Approach.AMBUSH, 1);
            Strategist.learn(profile, Approach.CHARGE, -1);
        }
        assertEquals(Approach.AMBUSH, Strategist.choose(profile, Personality.DUELIST, option -> true));
        for (int i = 0; i < 12; i++) {
            Strategist.learn(profile, Approach.AMBUSH, -1);
        }
        assertTrue(Strategist.choose(profile, Personality.ADAPTED, option -> true) != Approach.AMBUSH);
        assertEquals(Approach.CHARGE, Strategist.choose(profile, Personality.HUNTER, option -> option == Approach.CHARGE));
    }
}

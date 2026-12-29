package com.projectnemesis.brain;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.memory.Habit;
import com.projectnemesis.brain.memory.Knowledge;
import com.projectnemesis.brain.memory.MobProfile;
import com.projectnemesis.brain.memory.PlayerProfile;
import com.projectnemesis.brain.memory.Skill;
import com.projectnemesis.brain.plan.Approach;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Puts together what the brain page and the commands show. Only sent to somebody who may edit him. */
public final class BrainReport {
    private static final int MAX_PROFILES = 12;
    private static final int MAX_DIARY = 10;

    private BrainReport() {
    }

    public static CompoundTag write(Rival rival, MinecraftServer server) {
        Learning learning = rival.learning(server);
        Knowledge k = learning.knowledge();
        CompoundTag tag = new CompoundTag();
        tag.putString("State", rival.state().name());
        tag.putInt("Level", Skill.level(k.experience));
        tag.putInt("Fights", k.fights);
        tag.putInt("Wins", k.wins);
        tag.putInt("Losses", k.losses);
        tag.putLong("Dreams", k.dreams);
        tag.putInt("Deaths", rival.deaths());
        tag.putInt("Kills", rival.kills());
        tag.putInt("Reaction", Skill.delay(k.experience) * 50);
        tag.putInt("Instinct", Instinct.get().size());
        tag.putInt("Learned", learning.memory().learnedSize());
        writeNow(rival, server, tag);
        Dreamer.Progress dream = Rivals.get(server).dreamer().progress();
        if (dream.fights() > 0) {
            CompoundTag d = new CompoundTag();
            d.putString("About", dream.about());
            d.putInt("Fights", dream.fights());
            d.putFloat("Before", dream.before());
            d.putFloat("Now", dream.now());
            tag.put("Dream", d);
        }

        ListTag players = new ListTag();
        k.players().stream().filter(p -> p.fights > 0 || p.dreams > 0 || p.seen(Habit.ADVANCE) >= 10.0).sorted(Comparator.comparingLong((PlayerProfile p) -> -p.lastMet)).limit(MAX_PROFILES)
                .forEach(p -> players.add(player(p)));
        tag.put("Players", players);
        ListTag mobs = new ListTag();
        k.mobs().stream().filter(m -> m.fights > 0).sorted(Comparator.comparingLong((MobProfile m) -> -m.lastMet)).limit(MAX_PROFILES)
                .forEach(m -> mobs.add(mob(m)));
        tag.put("Mobs", mobs);

        ListTag diary = new ListTag();
        List<Knowledge.DiaryEntry> entries = new ArrayList<>(k.diary());
        long now = server.overworld().getGameTime();
        for (int i = entries.size() - 1; i >= Math.max(0, entries.size() - MAX_DIARY); i--) {
            Knowledge.DiaryEntry entry = entries.get(i);
            CompoundTag line = new CompoundTag();
            line.putInt("Minutes", (int) Math.min(1_000_000L, (now - entry.time()) / 1200L));
            line.putString("Key", entry.key());
            line.putString("Who", entry.who());
            line.putInt("Number", entry.number());
            diary.add(line);
        }
        tag.put("Diary", diary);
        return tag;
    }

    /** A player by his name, a mob by its translated name. */
    public static Component opponentName(String who) {
        ResourceLocation id = who.contains(":") ? ResourceLocation.tryParse(who) : null;
        EntityType<?> type = id == null || !ForgeRegistries.ENTITY_TYPES.containsKey(id) ? null : ForgeRegistries.ENTITY_TYPES.getValue(id);
        return type == null ? Component.literal(who) : type.getDescription();
    }

    /** One line of his diary. */
    public static MutableComponent diaryLine(CompoundTag line) {
        return Component.translatable("diary.projectnemesis." + line.getString("Key"), line.getInt("Minutes"), opponentName(line.getString("Who")),
                line.getInt("Number"));
    }

    /** One habit in words, for example "Blocks with a shield: 32 % (confirmed)". */
    public static MutableComponent habitLine(CompoundTag habit) {
        return Component.translatable("gui.projectnemesis.brain.habit",
                Component.translatable("habit.projectnemesis." + habit.getString("Key").toLowerCase(Locale.ROOT)), Math.round(habit.getFloat("Rate") * 100.0F),
                Component.translatable("confidence.projectnemesis." + habit.getString("Sure").toLowerCase(Locale.ROOT)));
    }

    private static void writeNow(Rival rival, MinecraftServer server, CompoundTag tag) {
        NemesisPlayer body = Rivals.get(server).body(rival);
        if (body == null) {
            tag.putString("Activity", rival.state() == Rival.State.AWAY ? "DEAD" : "GONE");
            return;
        }
        NemesisBrain brain = body.nemesisBrain();
        tag.putString("Activity", brain.hunter().activity().name());
        tag.putString("Approach", brain.approach().name());
        tag.putFloat("Health", body.getHealth());
        tag.putInt("Food", body.getFoodData().getFoodLevel());
        LivingEntity prey = brain.isFighting() ? brain.target() : brain.prey();
        if (prey != null) {
            tag.putString("Prey", prey.getName().getString());
            tag.putString("PreyWorld", prey.level().dimension().location().toString());
            tag.putInt("PreyDistance", prey.level() == body.level() ? Math.round(prey.distanceTo(body)) : -1);
        }
        tag.putFloat("Expectation", brain.isFighting() ? brain.expectation() : 0.0F);
    }

    private static CompoundTag player(PlayerProfile p) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Name", p.name);
        tag.putInt("Fights", p.fights);
        tag.putInt("Wins", p.wins);
        tag.putInt("Losses", p.losses);
        tag.putInt("Dreams", p.dreams);
        tag.putFloat("ChanceAtFirst", p.chanceAtFirst);
        tag.putFloat("Chance", p.chance);
        tag.putFloat("Understanding", p.understanding);
        tag.putFloat("HitDistance", p.hitDistance);
        ListTag habits = new ListTag();
        for (Habit habit : Habit.values()) {
            if (p.seen(habit) >= 1.0) {
                CompoundTag h = new CompoundTag();
                h.putString("Key", habit.name());
                h.putFloat("Rate", (float) p.rate(habit));
                h.putFloat("Usual", (float) habit.usual);
                h.putString("Sure", p.confidence(habit).name());
                habits.add(h);
            }
        }
        tag.put("Habits", habits);
        ListTag approaches = new ListTag();
        for (Approach approach : Approach.values()) {
            double[] counts = p.approaches.get(approach);
            if (counts[1] > 0.0) {
                CompoundTag a = new CompoundTag();
                a.putString("Key", approach.name());
                a.putFloat("Value", (float) (counts[0] / counts[1]));
                a.putFloat("Tries", (float) counts[1]);
                approaches.add(a);
            }
        }
        tag.put("Approaches", approaches);
        return tag;
    }

    private static CompoundTag mob(MobProfile m) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Key", m.key);
        tag.putInt("Fights", m.fights);
        tag.putInt("Wins", m.wins);
        tag.putInt("Losses", m.losses);
        tag.putInt("Dreams", m.dreams);
        tag.putFloat("ChanceAtFirst", m.chanceAtFirst);
        tag.putFloat("Chance", m.chance);
        tag.putBoolean("Boss", m.traits.boss);
        tag.putFloat("Damage", m.traits.meleeDamage);
        tag.putFloat("Reach", m.traits.meleeReach);
        tag.putFloat("Interval", m.traits.meleeInterval);
        tag.putFloat("Shot", m.traits.shotRange > 0.0F ? m.traits.shotDamage : 0.0F);
        tag.putFloat("Area", m.traits.areaRadius);
        tag.putFloat("Speed", m.traits.speed * 20.0F);
        tag.putFloat("Sure", m.confidence());
        return tag;
    }
}

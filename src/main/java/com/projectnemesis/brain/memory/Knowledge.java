package com.projectnemesis.brain.memory;

import com.projectnemesis.ProjectNemesis;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * His long-term memory in words and numbers: profiles of players and mobs, his experience and a short diary. The networks
 * lie in files of their own, see {@link BrainFiles}.
 */
public final class Knowledge {
    private static final int DATA_VERSION = 2;
    private static final int DIARY = 40;
    /** The region for fights with other Nemesis. */
    public static final String OWN_KIND = "nemesis";
    /** Added to the name of a region: the same opponent, but with guns. */
    public static final String GUNS = "-guns";

    private final Map<UUID, PlayerProfile> players = new HashMap<>();
    private final Map<String, MobProfile> mobs = new HashMap<>();
    /** One line per event, the newest last. */
    private final Deque<DiaryEntry> diary = new ArrayDeque<>();
    /** Experience from fights and dreams, see {@link Skill}. */
    public double experience;
    public int fights;
    public int wins;
    public int losses;
    public long dreams;
    /** From a version with a smaller brain. What he knows is still true, but he has to practice everything again. Not saved. */
    public boolean outgrown;

    /**
     * Something that happened to him.
     *
     * @param key  the last part of a translation key
     * @param who  a player name or the registry name of a mob
     */
    public record DiaryEntry(long time, String key, String who, int number) {
    }

    public PlayerProfile player(UUID id, String name) {
        PlayerProfile profile = this.players.computeIfAbsent(id, key -> new PlayerProfile(key, name));
        profile.name = name;
        return profile;
    }

    public PlayerProfile knownPlayer(UUID id) {
        return this.players.get(id);
    }

    public MobProfile mob(String key) {
        return this.mobs.computeIfAbsent(key, MobProfile::new);
    }

    public MobProfile knownMob(String key) {
        return this.mobs.get(key);
    }

    public Collection<PlayerProfile> players() {
        return this.players.values();
    }

    public Collection<MobProfile> mobs() {
        return this.mobs.values();
    }

    public Collection<DiaryEntry> diary() {
        return this.diary;
    }

    public void write(long time, String key, String who, int number) {
        this.diary.addLast(new DiaryEntry(time, key, who, number));
        while (this.diary.size() > DIARY) {
            this.diary.removeFirst();
        }
    }

    /**
     * Forgets the least important profiles if there are more than allowed.
     *
     * @return the forgotten keys, so their networks can be deleted as well
     */
    public Collection<String> limit(int maxPlayers, int maxMobs) {
        java.util.List<String> forgotten = new java.util.ArrayList<>();
        while (this.players.size() > maxPlayers) {
            PlayerProfile least = this.players.values().stream()
                    .min(Comparator.comparingDouble(p -> importance(p.fights, p.lastMet))).orElseThrow();
            this.players.remove(least.id);
            forgotten.add(playerKey(least.id));
        }
        while (this.mobs.size() > maxMobs) {
            MobProfile least = this.mobs.values().stream()
                    .min(Comparator.comparingDouble(p -> importance(p.fights, p.lastMet) + (p.traits.boss ? 20.0 : 0.0))).orElseThrow();
            this.mobs.remove(least.key);
            forgotten.add(mobKey(least.key));
        }
        return forgotten;
    }

    /** Many fights make a memory important, and a day in the game without meeting again lets it fade a little. */
    private static double importance(int fights, long lastMet) {
        return Math.log1p(fights) * 5.0 + lastMet / 24000.0;
    }

    public static String playerKey(UUID id) {
        return "player-" + id;
    }

    public static String mobKey(String registryName) {
        return "mob-" + registryName.replace(':', '-').replace('/', '-');
    }

    // ------------------------------------------------------------------ Saving

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("DataVersion", DATA_VERSION);
        tag.putDouble("Experience", this.experience);
        tag.putInt("Fights", this.fights);
        tag.putInt("Wins", this.wins);
        tag.putInt("Losses", this.losses);
        tag.putLong("Dreams", this.dreams);
        ListTag playerList = new ListTag();
        this.players.values().forEach(p -> playerList.add(p.save()));
        tag.put("Players", playerList);
        ListTag mobList = new ListTag();
        this.mobs.values().forEach(p -> mobList.add(p.save()));
        tag.put("Mobs", mobList);
        ListTag diaryList = new ListTag();
        for (DiaryEntry entry : this.diary) {
            CompoundTag line = new CompoundTag();
            line.putLong("Time", entry.time);
            line.putString("Key", entry.key);
            line.putString("Who", entry.who);
            line.putInt("Number", entry.number);
            diaryList.add(line);
        }
        tag.put("Diary", diaryList);
        return tag;
    }

    /** Every entry is read on its own, so a damaged one is skipped and the rest survives. */
    public static Knowledge load(CompoundTag tag) {
        Knowledge k = new Knowledge();
        double experience = tag.getDouble("Experience");
        k.experience = Double.isFinite(experience) ? Math.max(0.0, experience) : 0.0;
        k.fights = Math.max(0, tag.getInt("Fights"));
        k.wins = Math.max(0, tag.getInt("Wins"));
        k.losses = Math.max(0, tag.getInt("Losses"));
        k.dreams = Math.max(0L, tag.getLong("Dreams"));
        k.outgrown = tag.getInt("DataVersion") < DATA_VERSION;
        for (Tag entry : tag.getList("Players", Tag.TAG_COMPOUND)) {
            try {
                PlayerProfile profile = PlayerProfile.load((CompoundTag) entry);
                k.players.put(profile.id, profile);
            } catch (RuntimeException e) {
                ProjectNemesis.LOGGER.warn("Skipping a damaged player profile: {}", e.toString());
            }
        }
        for (Tag entry : tag.getList("Mobs", Tag.TAG_COMPOUND)) {
            try {
                MobProfile profile = MobProfile.load((CompoundTag) entry);
                if (!profile.key.isEmpty()) {
                    k.mobs.put(profile.key, profile);
                }
            } catch (RuntimeException e) {
                ProjectNemesis.LOGGER.warn("Skipping a damaged mob profile: {}", e.toString());
            }
        }
        for (Tag entry : tag.getList("Diary", Tag.TAG_COMPOUND)) {
            CompoundTag line = (CompoundTag) entry;
            k.write(line.getLong("Time"), line.getString("Key"), line.getString("Who"), line.getInt("Number"));
        }
        if (k.outgrown) {
            k.players.values().forEach(player -> {
                player.dreams = 0;
                player.chance = player.chanceAtFirst = -1.0F;
            });
            k.mobs.values().forEach(mob -> {
                mob.dreams = 0;
                mob.chance = mob.chanceAtFirst = -1.0F;
            });
        }
        return k;
    }
}

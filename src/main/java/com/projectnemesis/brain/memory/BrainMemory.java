package com.projectnemesis.brain.memory;

import com.projectnemesis.brain.Instinct;
import com.projectnemesis.brain.dream.Records;
import com.projectnemesis.brain.net.Region;
import com.projectnemesis.config.NemesisConfig;
import net.minecraft.nbt.CompoundTag;

import javax.annotation.Nullable;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Everything one Nemesis has learned: his knowledge, one region of the network per opponent, a copy of the style of every
 * player and the moments these copies are made from. It belongs to him, not to his body, so it survives his death.
 *
 * <p>Only the server thread uses this class. Regions are never changed after they were stored here, so the dream thread
 * can read them at any time.
 */
public final class BrainMemory {
    private static final String KNOWLEDGE = "knowledge.dat";

    private final BrainFiles files;
    private final Knowledge knowledge;
    private final Map<String, Region> regions = new HashMap<>();
    private final Map<UUID, Region> mirrors = new HashMap<>();
    private final Map<UUID, Records> records = new HashMap<>();
    /** Files that have changed since the last time everything was saved. */
    private final Set<String> changed = new HashSet<>();
    private final Set<String> missing = new HashSet<>();

    public BrainMemory(Path folder) {
        this.files = new BrainFiles(folder);
        CompoundTag tag = this.files.readTag(KNOWLEDGE);
        this.knowledge = tag == null ? new Knowledge() : Knowledge.load(tag);
        if (this.knowledge.outgrown) {
            // These belong to the smaller brain of version 1.0. The moments he has watched are still worth something.
            this.files.deleteAll("regions");
            this.files.deleteAll("mirrors");
        }
    }

    public Knowledge knowledge() {
        return this.knowledge;
    }

    private static String regionFile(String key) {
        return "regions/" + key + ".bin";
    }

    private static String mirrorFile(UUID player) {
        return "mirrors/" + player + ".bin";
    }

    private static String recordFile(UUID player) {
        return "moments/" + player + ".bin";
    }

    @Nullable
    private Region readRegion(String file) {
        if (this.missing.contains(file)) {
            return null;
        }
        Region region = this.files.read(file, in -> {
            Region loaded = Instinct.emptyRegion();
            loaded.read(in);
            return loaded;
        });
        if (region == null) {
            this.missing.add(file);
        }
        return region;
    }

    /** The part of the brain for one opponent, or his instinct if he has not dreamed of this one yet. */
    public Region region(String key, Region instinct) {
        Region known = this.regions.get(key);
        if (known == null) {
            known = this.readRegion(regionFile(key));
            if (known == null) {
                return instinct;
            }
            this.regions.put(key, known);
        }
        return known;
    }

    public void learned(String key, Region region) {
        this.regions.put(key, region);
        this.changed.add(regionFile(key));
    }

    /** The copy of how a player fights. */
    public Region mirror(UUID player) {
        Region known = this.mirrors.get(player);
        if (known == null) {
            known = this.readRegion(mirrorFile(player));
            if (known == null) {
                return Instinct.get().human;
            }
            this.mirrors.put(player, known);
        }
        return known;
    }

    public void copied(UUID player, Region mirror) {
        this.mirrors.put(player, mirror);
        this.changed.add(mirrorFile(player));
    }

    public Records records(UUID player) {
        return this.records.computeIfAbsent(player, id -> {
            int capacity = NemesisConfig.MOMENTS_PER_PLAYER.get();
            Records saved = this.files.read(recordFile(id), in -> Records.read(in, capacity));
            return saved == null ? new Records(capacity) : saved;
        });
    }

    public void recorded(UUID player) {
        this.changed.add(recordFile(player));
    }

    /** Numbers in the network that belong to his own experience. */
    public int learnedSize() {
        int sum = 0;
        for (MobProfile mob : this.knowledge.mobs()) {
            sum += mob.dreams > 0 ? Instinct.get().mob.size() : 0;
        }
        for (PlayerProfile player : this.knowledge.players()) {
            sum += player.dreams > 0 ? 2 * Instinct.get().player.size() : 0;
        }
        return sum;
    }

    /**
     * Writes what has changed. Knowledge is always written, it is small.
     *
     * @param now wait until everything is on the disk, needed when the server stops
     */
    public void save(boolean now) {
        for (String key : this.knowledge.limit(NemesisConfig.MAX_PLAYERS_REMEMBERED.get(), NemesisConfig.MAX_MOBS_REMEMBERED.get())) {
            for (String each : new String[]{key, key + Knowledge.GUNS}) {
                this.regions.remove(each);
                this.files.inBackground(() -> this.files.delete(regionFile(each)));
            }
        }
        List<Runnable> work = new ArrayList<>();
        CompoundTag tag = this.knowledge.save();
        work.add(() -> this.files.writeTag(KNOWLEDGE, tag));
        this.regions.forEach((key, region) -> {
            String file = regionFile(key);
            if (this.changed.remove(file)) {
                this.missing.remove(file);
                work.add(() -> this.files.write(file, region::write));
            }
        });
        this.mirrors.forEach((player, region) -> {
            String file = mirrorFile(player);
            if (this.changed.remove(file)) {
                this.missing.remove(file);
                work.add(() -> this.files.write(file, region::write));
            }
        });
        this.records.forEach((player, moments) -> {
            String file = recordFile(player);
            if (this.changed.remove(file)) {
                Records copy = now ? moments : moments.copy();
                work.add(() -> this.files.write(file, copy::write));
            }
        });
        work.forEach(this.files::inBackground);
        if (now) {
            this.files.finish();
        }
    }

    /** Deletes everything he has learned from the disk. */
    public void erase() {
        this.files.erase();
    }

    /** Frees regions and moments he does not need at the moment. They are read again when he meets the opponent. */
    public void rest() {
        if (!this.files.idle()) {
            // Something is still on its way to the disk, so reading it again could bring back an old state
            return;
        }
        this.regions.keySet().removeIf(key -> !this.changed.contains(regionFile(key)));
        this.mirrors.keySet().removeIf(player -> !this.changed.contains(mirrorFile(player)));
        this.records.keySet().removeIf(player -> !this.changed.contains(recordFile(player)));
    }
}

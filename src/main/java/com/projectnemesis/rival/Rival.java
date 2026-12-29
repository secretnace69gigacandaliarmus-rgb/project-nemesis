package com.projectnemesis.rival;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.Learning;
import com.projectnemesis.brain.memory.BrainMemory;
import com.projectnemesis.brain.plan.Personality;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.customization.Appearance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.storage.LevelResource;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * One Nemesis as a person: name, skin, character, gear he brings along, whom he hunts and what he has learned. His body
 * comes and goes, this stays with the world.
 */
public final class Rival {
    public enum State {
        /** In the game, or he will be as soon as somebody plays. */
        PRESENT,
        /** Dead. He comes back. */
        AWAY,
        /** Sent away. He keeps his memory in case he is called again. */
        DISMISSED
    }

    public static final String DEFAULT_NAME = "Nemesis";

    private final UUID id;
    private Appearance appearance = Appearance.DEFAULT;
    private Personality personality = Personality.DUELIST;
    private State state = State.PRESENT;
    /** Gear somebody has given him in the editor, null if he brings gear like that of his prey. */
    @Nullable
    private ListTag gear;

    @Nullable
    private UUID prey;
    /** A mob or boss somebody has set him on. */
    @Nullable
    private UUID mobPrey;
    /** Game time until which he leaves a player alone. */
    private final Map<UUID, Long> peace = new HashMap<>();

    int deaths;
    int kills;
    long diedAt;
    /** He has just joined and not fought yet, so his gear may still be adjusted. */
    boolean fresh;
    @Nullable
    private Learning learning;

    public Rival(UUID id) {
        this.id = id;
    }

    public UUID id() {
        return this.id;
    }

    public Appearance appearance() {
        return this.appearance;
    }

    public void setAppearance(Appearance appearance) {
        this.appearance = appearance;
    }

    public Personality personality() {
        return this.personality;
    }

    public void setPersonality(Personality personality) {
        this.personality = personality;
        if (this.learning != null) {
            this.learning.personality(personality);
        }
    }

    public State state() {
        return this.state;
    }

    void setState(State state) {
        this.state = state;
    }

    public int deaths() {
        return this.deaths;
    }

    public int kills() {
        return this.kills;
    }

    @Nullable
    public ListTag gear() {
        return this.gear;
    }

    /** @param gear null to bring the same gear as his prey again */
    public void setGear(@Nullable ListTag gear) {
        this.gear = gear;
    }

    /** The name as text. */
    public String name() {
        return this.appearance.name().isEmpty() ? DEFAULT_NAME : this.appearance.name();
    }

    /** Names of players may only have 16 plain characters, otherwise other games refuse to show him. */
    public String profileName(MinecraftServer server) {
        String plain = this.name().replace(' ', '_').replaceAll("[^A-Za-z0-9_]", "");
        if (plain.isEmpty()) {
            plain = DEFAULT_NAME;
        }
        plain = plain.length() > 16 ? plain.substring(0, 16) : plain;
        String result = plain;
        for (int i = 2; ; i++) {
            ServerPlayer other = server.getPlayerList().getPlayerByName(result);
            if (other == null || other.getUUID().equals(this.id)) {
                return result;
            }
            String number = Integer.toString(i);
            result = plain.substring(0, Math.min(plain.length(), 16 - number.length())) + number;
        }
    }

    /** What he has learned. Loaded when it is needed for the first time. */
    public Learning learning(MinecraftServer server) {
        if (this.learning == null) {
            BrainMemory memory = new BrainMemory(server.getWorldPath(LevelResource.ROOT).resolve("projectnemesis").resolve(this.id.toString()));
            this.learning = new Learning(server, this.id, memory, Rivals.get(server).dreamer(), this.personality);
        }
        return this.learning;
    }

    @Nullable
    Learning learningIfLoaded() {
        return this.learning;
    }

    // ------------------------------------------------------------------ Whom he hunts

    public void hunt(@Nullable LivingEntity target) {
        if (target == null) {
            this.prey = null;
            this.mobPrey = null;
        } else if (target instanceof ServerPlayer) {
            this.prey = target.getUUID();
            this.mobPrey = null;
            this.peace.remove(target.getUUID());
        } else {
            this.mobPrey = target.getUUID();
        }
    }

    public boolean atPeaceWith(UUID player, long now) {
        Long until = this.peace.get(player);
        return until != null && until > now;
    }

    /** Whom he goes after right now: the mob he was set on, his chosen player, or the nearest one. */
    @Nullable
    public LivingEntity prey(NemesisPlayer body) {
        MinecraftServer server = body.server;
        if (this.mobPrey != null) {
            for (ServerLevel level : server.getAllLevels()) {
                if (level.getEntity(this.mobPrey) instanceof LivingEntity mob) {
                    if (mob.isAlive()) {
                        return mob;
                    }
                    this.mobPrey = null;
                    break;
                }
            }
        }
        return this.playerPrey(server, body);
    }

    /** @param body his body if he has one at the moment */
    @Nullable
    public ServerPlayer playerPrey(MinecraftServer server, @Nullable Entity body) {
        long now = server.overworld().getGameTime();
        if (this.prey != null) {
            ServerPlayer chosen = server.getPlayerList().getPlayer(this.prey);
            if (chosen != null) {
                return this.huntable(chosen, now) ? chosen : null;
            }
        }
        ServerPlayer nearest = server.getPlayerList().getPlayers().stream()
                .filter(player -> !(player instanceof NemesisPlayer) && this.huntable(player, now))
                .min(Comparator.comparingDouble(player -> body == null ? 0.0
                        : player.level() == body.level() ? player.distanceToSqr(body) : 1.0E12)).orElse(null);
        if (nearest != null && this.prey == null) {
            this.prey = nearest.getUUID();
        }
        return nearest;
    }

    private boolean huntable(ServerPlayer player, long now) {
        return player.isAlive() && !player.isSpectator() && !this.atPeaceWith(player.getUUID(), now);
    }

    /** He has defeated a player and leaves him alone for a while. */
    public void hasWon(UUID player, MinecraftServer server) {
        this.kills++;
        if (server.getPlayerList().getPlayer(player) != null) {
            this.peace.put(player, server.overworld().getGameTime() + NemesisConfig.PEACE_AFTER_WIN.get() * 20L);
            Rivals.get(server).say(this, "won", 0);
        }
        Rivals.get(server).setDirty();
    }

    // ------------------------------------------------------------------ Saving

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", this.id);
        tag.put("Appearance", this.appearance.save());
        tag.putString("Personality", this.personality.name());
        tag.putString("State", this.state.name());
        if (this.gear != null) {
            tag.put("Gear", this.gear);
        }
        if (this.prey != null) {
            tag.putUUID("Prey", this.prey);
        }
        if (this.mobPrey != null) {
            tag.putUUID("MobPrey", this.mobPrey);
        }
        CompoundTag peaceTag = new CompoundTag();
        this.peace.forEach((player, until) -> peaceTag.putLong(player.toString(), until));
        tag.put("Peace", peaceTag);
        tag.putInt("Deaths", this.deaths);
        tag.putInt("Kills", this.kills);
        tag.putLong("DiedAt", this.diedAt);
        tag.putBoolean("Fresh", this.fresh);
        return tag;
    }

    static Rival load(CompoundTag tag) {
        Rival rival = new Rival(tag.getUUID("Id"));
        rival.appearance = Appearance.load(tag.getCompound("Appearance"));
        rival.personality = Personality.byName(tag.getString("Personality"));
        try {
            rival.state = State.valueOf(tag.getString("State"));
        } catch (IllegalArgumentException e) {
            rival.state = State.PRESENT;
        }
        rival.gear = tag.contains("Gear", Tag.TAG_LIST) ? tag.getList("Gear", Tag.TAG_COMPOUND) : null;
        rival.prey = tag.hasUUID("Prey") ? tag.getUUID("Prey") : null;
        rival.mobPrey = tag.hasUUID("MobPrey") ? tag.getUUID("MobPrey") : null;
        CompoundTag peaceTag = tag.getCompound("Peace");
        for (String key : peaceTag.getAllKeys()) {
            try {
                rival.peace.put(UUID.fromString(key), peaceTag.getLong(key));
            } catch (IllegalArgumentException ignored) {
                // Not a player, so nobody misses it
            }
        }
        rival.deaths = tag.getInt("Deaths");
        rival.kills = tag.getInt("Kills");
        rival.diedAt = tag.getLong("DiedAt");
        rival.fresh = tag.getBoolean("Fresh");
        return rival;
    }
}

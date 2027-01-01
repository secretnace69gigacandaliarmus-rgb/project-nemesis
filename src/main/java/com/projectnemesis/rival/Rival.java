package com.projectnemesis.rival;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.Learning;
import com.projectnemesis.brain.memory.BrainMemory;
import com.projectnemesis.brain.plan.Personality;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.GearChoice;
import com.projectnemesis.squad.Order;
import com.projectnemesis.squad.Route;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.storage.LevelResource;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * One Nemesis as a person: name, skin, character, gear he brings along, his team, what he has been told to do and what he
 * has learned. His body comes and goes, this stays with the world.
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
    /** What was chosen for him alone, null if he brings what his team brings. */
    @Nullable
    private GearChoice choice;

    /** His team, 0 if he has none. See {@link com.projectnemesis.squad.Squads}. */
    private int squad;
    /** Only for him. Otherwise he does what his team does. */
    @Nullable
    private Order order;
    private boolean awake = true;
    private Physique physique = Physique.NORMAL;
    /** As long as a game wants it he has another body. It is never saved. */
    @Nullable
    private Physique disguise;
    /** A way somebody has drawn for him, and the point he goes to at the moment. */
    @Nullable
    private Route route;
    private int step;
    /** Game time until which he leaves a player alone. */
    private final Map<UUID, Long> peace = new HashMap<>();

    int deaths;
    int kills;
    long diedAt;
    @Nullable
    GlobalPos diedWhere;
    /** A game is over, so he comes back without the usual wait. */
    boolean returnsSoon;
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

    @Nullable
    public GearChoice choice() {
        return this.choice;
    }

    /** Use {@link com.projectnemesis.squad.Squads#equip}, so he gets it at once. */
    public void choose(@Nullable GearChoice choice) {
        this.choice = choice;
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
            if (memory.knowledge().outgrown) {
                this.learning.relearn();
            }
        }
        return this.learning;
    }

    @Nullable
    Learning learningIfLoaded() {
        return this.learning;
    }

    // ------------------------------------------------------------------ His team and his order

    public int squad() {
        return this.squad;
    }

    /** Use {@link com.projectnemesis.squad.Squads#join}, so everybody else learns about it. */
    public void join(int squad) {
        this.squad = squad;
    }

    @Nullable
    public Order order() {
        return this.order;
    }

    public void order(@Nullable Order order) {
        this.order = order;
    }

    /** Whether he is switched on. */
    public boolean awake() {
        return this.awake;
    }

    public void wake(boolean awake) {
        this.awake = awake;
    }

    /** He has used something of what he has brought along. Until then it changes when his prey changes its gear. */
    public void opened() {
        this.fresh = false;
    }

    /** What is different about his body right now. */
    public Physique physique() {
        return this.disguise != null ? this.disguise : this.physique;
    }

    /** What somebody has chosen for him, no matter what a game does with him at the moment. */
    public Physique ownPhysique() {
        return this.physique;
    }

    void disguise(@Nullable Physique physique) {
        this.disguise = physique;
    }

    /** Use {@link Rivals#shape}, so everybody can see it at once. */
    void setPhysique(Physique physique) {
        this.physique = physique;
    }

    @Nullable
    public Route route() {
        return this.route;
    }

    /** The point of his route he goes to at the moment. */
    public int step() {
        return this.step;
    }

    /** @param step the point he begins with */
    public void setRoute(@Nullable Route route, int step) {
        this.route = route == null || route.points().isEmpty() ? null : route;
        this.step = this.route == null ? 0 : Math.max(0, Math.min(this.route.points().size() - 1, step));
    }

    /** An order only for him: a player is hunted, everything else is attacked. Null and he does again what the others do. */
    public void hunt(@Nullable LivingEntity target) {
        if (target == null) {
            this.order = null;
        } else if (target instanceof ServerPlayer player && !(player instanceof NemesisPlayer)) {
            this.order = Order.about(Duty.HUNT, target);
            this.peace.remove(target.getUUID());
        } else {
            this.order = Order.about(Duty.ATTACK, target).after(this.order == null ? Order.HUNT : this.order);
        }
    }

    void endPeace(UUID player) {
        this.peace.remove(player);
    }

    public boolean atPeaceWith(UUID player, long now) {
        Long until = this.peace.get(player);
        return until != null && until > now;
    }

    /** He has defeated a player and leaves him alone for a while. */
    public void hasWon(UUID player, MinecraftServer server) {
        this.kills++;
        ServerPlayer loser = server.getPlayerList().getPlayer(player);
        if (loser != null && !(loser instanceof NemesisPlayer)) {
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
        if (this.choice != null) {
            tag.put("Choice", this.choice.save());
        }
        tag.putInt("Team", this.squad);
        if (this.order != null) {
            tag.put("Order", this.order.save());
        }
        tag.putBoolean("Awake", this.awake);
        if (!this.physique.isNormal()) {
            tag.put("Physique", this.physique.save());
        }
        if (this.route != null) {
            tag.put("Route", this.route.save());
            tag.putInt("Step", this.step);
        }
        if (this.diedWhere != null) {
            GlobalPos.CODEC.encodeStart(NbtOps.INSTANCE, this.diedWhere).result().ifPresent(place -> tag.put("DiedWhere", place));
        }
        tag.putBoolean("ReturnsSoon", this.returnsSoon);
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
        rival.choice = tag.contains("Choice") ? GearChoice.load(tag.getCompound("Choice")) : null;
        rival.squad = tag.getInt("Team");
        if (tag.contains("Order")) {
            rival.order = Order.load(tag.getCompound("Order"));
        } else if (tag.hasUUID("MobPrey")) {
            // Version 1.0 could only set him on a mob
            rival.order = Order.about(Duty.ATTACK, tag.getUUID("MobPrey"), "").after(Order.HUNT);
        }
        rival.awake = !tag.contains("Awake") || tag.getBoolean("Awake");
        rival.physique = Physique.load(tag.getCompound("Physique"));
        if (tag.contains("Route")) {
            rival.setRoute(Route.load(tag.getCompound("Route")), tag.getInt("Step"));
        }
        rival.diedWhere = tag.contains("DiedWhere") ? GlobalPos.CODEC.parse(NbtOps.INSTANCE, tag.get("DiedWhere")).result().orElse(null) : null;
        rival.returnsSoon = tag.getBoolean("ReturnsSoon");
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

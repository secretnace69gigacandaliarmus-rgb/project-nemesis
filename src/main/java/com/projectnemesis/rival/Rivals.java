package com.projectnemesis.rival;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.Dreamer;
import com.projectnemesis.brain.Learning;
import com.projectnemesis.brain.memory.PlayerProfile;
import com.projectnemesis.brain.plan.Personality;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.customization.StarterTemplate;
import com.projectnemesis.networking.ModNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * All Nemesis of a world: who exists, who is in the game right now and who comes back when. Saved in
 * {@code data/projectnemesis_rivals.dat}.
 */
public final class Rivals extends SavedData {
    private static final String FILE = ProjectNemesis.MOD_ID + "_rivals";
    private static final int DATA_VERSION = 1;
    private static final int FALL_OVER_TICKS = 24;

    private final MinecraftServer server;
    private final List<Rival> rivals = new ArrayList<>();
    private final PortalMemory portals = new PortalMemory();
    private boolean everAppeared;
    private long played;
    @Nullable
    private Dreamer dreamer;
    private int lastWords;

    private Rivals(MinecraftServer server) {
        this.server = server;
    }

    public static Rivals get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(tag -> load(server, tag), () -> new Rivals(server), FILE);
    }

    public PortalMemory portals() {
        return this.portals;
    }

    public List<Rival> all() {
        return Collections.unmodifiableList(this.rivals);
    }

    public Dreamer dreamer() {
        if (this.dreamer == null) {
            this.dreamer = new Dreamer(this.server);
        }
        return this.dreamer;
    }

    /** His body, or null while he is not in the game. */
    @Nullable
    public NemesisPlayer body(Rival rival) {
        return this.server.getPlayerList().getPlayer(rival.id()) instanceof NemesisPlayer body ? body : null;
    }

    public List<NemesisPlayer> bodies() {
        List<NemesisPlayer> bodies = new ArrayList<>();
        for (Rival rival : this.rivals) {
            NemesisPlayer body = this.body(rival);
            if (body != null) {
                bodies.add(body);
            }
        }
        return bodies;
    }

    @Nullable
    public Rival byId(UUID id) {
        return this.rivals.stream().filter(rival -> rival.id().equals(id)).findFirst().orElse(null);
    }

    @Nullable
    public Rival byName(String name) {
        return this.rivals.stream().filter(rival -> rival.name().equalsIgnoreCase(name) || rival.profileName(this.server).equalsIgnoreCase(name))
                .findFirst().orElse(null);
    }

    private List<ServerPlayer> realPlayers() {
        return this.server.getPlayerList().getPlayers().stream().filter(player -> !(player instanceof NemesisPlayer)).toList();
    }

    // ------------------------------------------------------------------ Coming and going

    /**
     * Calls one into the game: first one who is dead at the moment, then one who was sent away, and only if there is no
     * such one somebody new.
     *
     * @return null if there are already as many as allowed
     */
    @Nullable
    public NemesisPlayer summon(ServerLevel level, Vec3 place, @Nullable ServerPlayer by) {
        Rival rival = this.waiting(Rival.State.AWAY);
        if (rival == null) {
            long active = this.rivals.stream().filter(other -> other.state() != Rival.State.DISMISSED).count();
            if (active >= NemesisConfig.MAX_ACTIVE.get()) {
                return null;
            }
            rival = this.waiting(Rival.State.DISMISSED);
        }
        if (rival == null) {
            rival = new Rival(UUID.randomUUID());
            rival.setPersonality(Personality.values()[level.getRandom().nextInt(Personality.values().length)]);
            StarterTemplate template = StarterTemplate.get(this.server);
            rival.setAppearance(this.freeName(template.appearance()));
            rival.setGear(template.gear());
            this.rivals.add(rival);
        }
        if (by != null) {
            rival.hunt(by);
        }
        return this.enter(rival, level, place);
    }

    @Nullable
    private Rival waiting(Rival.State state) {
        return this.rivals.stream().filter(rival -> rival.state() == state && this.body(rival) == null).findFirst().orElse(null);
    }

    /** Two of them with the same name would be hard to tell apart. */
    private Appearance freeName(Appearance wanted) {
        String base = wanted.name().isEmpty() ? Rival.DEFAULT_NAME : wanted.name();
        String name = base;
        for (int i = 2; this.byName(name) != null; i++) {
            name = base + " " + i;
        }
        return name.equals(base) ? wanted : new Appearance(name, wanted.color(), wanted.nameVisible(), wanted.skin(), wanted.arms());
    }

    private NemesisPlayer enter(Rival rival, @Nullable ServerLevel level, @Nullable Vec3 place) {
        rival.setState(Rival.State.PRESENT);
        this.everAppeared = true;
        // Everybody has to know his name and skin before they see him
        ModNetwork.tellEveryone(this.server, rival);
        NemesisPlayer body = NemesisPlayer.join(this.server, rival, level, place);
        if (place != null) {
            StarterGear.give(body, rival, rival.playerPrey(this.server, body));
            rival.fresh = true;
        }
        this.setDirty();
        return body;
    }

    /** Sends him away. He keeps what he has learned and comes back when he is summoned again. */
    public void dismiss(Rival rival) {
        rival.setState(Rival.State.DISMISSED);
        NemesisPlayer body = this.body(rival);
        if (body != null) {
            this.leave(body);
        }
        this.setDirty();
    }

    /** Sends him away and erases everything he has learned. */
    public void forget(Rival rival) {
        this.dismiss(rival);
        this.rivals.remove(rival);
        rival.learning(this.server).memory().erase();
        // What the server keeps about every player who has ever been here
        String id = rival.id().toString();
        this.delete(LevelResource.PLAYER_DATA_DIR, id + ".dat");
        this.delete(LevelResource.PLAYER_DATA_DIR, id + ".dat_old");
        this.delete(LevelResource.PLAYER_STATS_DIR, id + ".json");
        this.delete(LevelResource.PLAYER_ADVANCEMENTS_DIR, id + ".json");
        this.setDirty();
    }

    private void delete(LevelResource folder, String name) {
        try {
            Files.deleteIfExists(this.server.getWorldPath(folder).resolve(name));
        } catch (IOException e) {
            ProjectNemesis.LOGGER.warn("Could not delete {}: {}", name, e.toString());
        }
    }

    private void leave(NemesisPlayer body) {
        this.server.getPlayerList().broadcastSystemMessage(Component.translatable("multiplayer.player.left", body.getDisplayName())
                .withStyle(net.minecraft.ChatFormatting.YELLOW), false);
        body.leave();
        Learning learning = body.rival().learningIfLoaded();
        if (learning != null) {
            learning.memory().save(false);
        }
    }

    public void died(Rival rival, DamageSource source) {
        rival.deaths++;
        rival.diedAt = this.server.overworld().getGameTime();
        rival.setState(NemesisConfig.RETURNS.get() ? Rival.State.AWAY : Rival.State.DISMISSED);
        this.setDirty();
    }

    // ------------------------------------------------------------------ Every tick

    public void tick() {
        List<ServerPlayer> players = this.realPlayers();
        boolean active = !players.isEmpty() || NemesisConfig.PLAYS_ALONE.get();
        for (Rival rival : List.copyOf(this.rivals)) {
            NemesisPlayer body = this.body(rival);
            if (body != null) {
                this.care(rival, body, active);
            } else if (active) {
                this.maybeReturn(rival);
            }
        }
        if (!players.isEmpty()) {
            this.played++;
            if (this.played % 1200 == 0) {
                this.setDirty();
                this.maybeAppear(players);
            }
        }
    }

    private void care(Rival rival, NemesisPlayer body, boolean active) {
        if (body.isDeadOrDying()) {
            if (body.deathTime >= FALL_OVER_TICKS - 5 || body.isRemoved()) {
                // Like the respawn button: the next body starts healthy, with nothing but his experience
                body.setHealth(body.getMaxHealth());
                body.removeAllEffects();
                body.clearFire();
                body.getFoodData().setFoodLevel(20);
                body.getFoodData().setSaturation(5.0F);
                if (!body.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) {
                    body.getInventory().clearContent();
                }
                this.leave(body);
            }
            return;
        }
        if (!active) {
            // Nobody plays, so he does not either. He is back as soon as somebody joins.
            this.leave(body);
            return;
        }
        body.loadSurroundings();
        if (rival.fresh && body.tickCount % 40 == 0) {
            if (body.nemesisBrain().isFighting()) {
                rival.fresh = false;
            } else {
                ServerPlayer prey = rival.playerPrey(this.server, body);
                if (prey != null && !prey.isCreative()) {
                    StarterGear.give(body, rival, prey);
                }
            }
        }
    }

    private void maybeReturn(Rival rival) {
        if (rival.state() == Rival.State.PRESENT) {
            // After loading the world he goes on where he was
            this.enter(rival, null, null);
            return;
        }
        if (rival.state() != Rival.State.AWAY || this.server.getTickCount() % 20 != 0) {
            return;
        }
        long gone = this.server.overworld().getGameTime() - rival.diedAt;
        boolean ready = gone >= NemesisConfig.MIN_RETURN.get() * 20L && !rival.learning(this.server).thinking();
        ServerPlayer prey = rival.playerPrey(this.server, null);
        if (prey == null || !ready && gone < NemesisConfig.MAX_RETURN.get() * 20L) {
            return;
        }
        ServerLevel level = prey.serverLevel();
        BlockPos spot = placeNear(level, prey.blockPosition(), level.getRandom(), NemesisConfig.RETURN_DISTANCE.get());
        this.enter(rival, level, Vec3.atBottomCenterOf(spot));
        PlayerProfile profile = rival.learning(this.server).knowledge().knownPlayer(prey.getUUID());
        if (profile != null && profile.dreams > 0) {
            this.say(rival, "returned", profile.dreams);
        }
    }

    private void maybeAppear(List<ServerPlayer> players) {
        if (this.everAppeared || !NemesisConfig.APPEARS_BY_HIMSELF.get() || this.played < NemesisConfig.APPEARS_AFTER.get() * 1200L) {
            return;
        }
        ServerPlayer first = players.get(this.server.overworld().getRandom().nextInt(players.size()));
        if (!first.isSpectator()) {
            ServerLevel level = first.serverLevel();
            this.summon(level, Vec3.atBottomCenterOf(placeNear(level, first.blockPosition(), level.getRandom(), NemesisConfig.RETURN_DISTANCE.get())), first);
        }
    }

    /** A place to stand at about this distance, if possible in land that is loaded already. */
    public static BlockPos placeNear(ServerLevel level, BlockPos center, RandomSource random, int distance) {
        BlockPos fallback = center;
        for (int i = 0; i < 40; i++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double away = distance * (i < 20 ? 1.0 : 1.0 - (i - 20) * 0.03) * (0.9 + random.nextDouble() * 0.2);
            int x = center.getX() + Mth.floor(Math.cos(angle) * away);
            int z = center.getZ() + Mth.floor(Math.sin(angle) * away);
            if (!level.hasChunk(x >> 4, z >> 4)) {
                continue;
            }
            BlockPos spot = stand(level, x, center.getY(), z);
            if (spot != null) {
                return spot;
            }
        }
        double angle = random.nextDouble() * Math.PI * 2.0;
        BlockPos far = center.offset(Mth.floor(Math.cos(angle) * distance), 0, Mth.floor(Math.sin(angle) * distance));
        // Loads this one piece of land
        level.getChunkAt(far);
        BlockPos spot = stand(level, far.getX(), far.getY(), far.getZ());
        return spot == null ? fallback : spot;
    }

    @Nullable
    private static BlockPos stand(ServerLevel level, int x, int y, int z) {
        if (level.dimensionType().hasCeiling()) {
            for (int d = 0; d < 48; d++) {
                for (int side = -1; side <= 1; side += 2) {
                    BlockPos pos = new BlockPos(x, y + d * side, z);
                    if (free(level, pos) && free(level, pos.above()) && level.getBlockState(pos.below()).isCollisionShapeFullBlock(level, pos.below())) {
                        return pos;
                    }
                }
            }
            return null;
        }
        BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, new BlockPos(x, 0, z));
        if (top.getY() <= level.getMinBuildHeight() + 1 || !level.getBlockState(top.below()).getFluidState().isEmpty()) {
            return null;
        }
        return top;
    }

    private static boolean free(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getFluidState().isEmpty() && state.getCollisionShape(level, pos).isEmpty() && !com.projectnemesis.brain.sense.Surveyor.hurts(state);
    }

    // ------------------------------------------------------------------ Words

    /** He writes something in the chat, like players do. Not too often. */
    public void say(Rival rival, String key, int number) {
        if (!NemesisConfig.CHAT.get() || this.server.getTickCount() - this.lastWords < 200 && this.lastWords > 0) {
            return;
        }
        this.lastWords = this.server.getTickCount();
        int variant = 1 + this.server.overworld().getRandom().nextInt(3);
        Component name = displayName(rival);
        this.server.getPlayerList().broadcastSystemMessage(Component.translatable("chat.type.text", name,
                Component.translatable("chat.projectnemesis." + key + "." + variant, number)), false);
    }

    public static Component displayName(Rival rival) {
        Component styled = rival.appearance().styledName();
        return styled == null ? Component.literal(Rival.DEFAULT_NAME) : styled;
    }

    // ------------------------------------------------------------------ Saving

    /** Writes everything he has learned to the disk. */
    public void saveMemories(boolean now) {
        for (Rival rival : this.rivals) {
            Learning learning = rival.learningIfLoaded();
            if (learning != null) {
                NemesisPlayer body = this.body(rival);
                if (!now && (body == null || !body.nemesisBrain().isFighting())) {
                    learning.memory().rest();
                }
                learning.memory().save(now);
            }
        }
    }

    /** The server stops. */
    public void stop() {
        if (this.dreamer != null) {
            this.dreamer.stop();
            this.dreamer = null;
        }
        for (NemesisPlayer body : this.bodies()) {
            body.nemesisBrain().close();
        }
        this.saveMemories(true);
        this.setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt("DataVersion", DATA_VERSION);
        ListTag list = new ListTag();
        this.rivals.forEach(rival -> list.add(rival.save()));
        tag.put("Rivals", list);
        tag.put("Portals", this.portals.save());
        tag.putBoolean("EverAppeared", this.everAppeared);
        tag.putLong("Played", this.played);
        return tag;
    }

    private static Rivals load(MinecraftServer server, CompoundTag tag) {
        Rivals rivals = new Rivals(server);
        for (Tag entry : tag.getList("Rivals", Tag.TAG_COMPOUND)) {
            try {
                rivals.rivals.add(Rival.load((CompoundTag) entry));
            } catch (RuntimeException e) {
                ProjectNemesis.LOGGER.error("Skipping a damaged entry of the Nemesis list", e);
            }
        }
        rivals.portals.load(tag.getList("Portals", Tag.TAG_COMPOUND));
        rivals.everAppeared = tag.getBoolean("EverAppeared");
        rivals.played = tag.getLong("Played");
        return rivals;
    }
}

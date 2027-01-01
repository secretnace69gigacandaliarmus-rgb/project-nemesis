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
import com.projectnemesis.director.Directors;
import com.projectnemesis.hunt.Spots;
import com.projectnemesis.networking.ModNetwork;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.Match;
import com.projectnemesis.squad.Order;
import com.projectnemesis.squad.Squad;
import com.projectnemesis.squad.Squads;
import com.projectnemesis.squad.Treasure;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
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
import net.minecraft.world.entity.LivingEntity;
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
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * All Nemesis of a world: who exists, who is in the game right now and who comes back when. Saved in
 * {@code data/projectnemesis_rivals.dat}.
 */
public final class Rivals extends SavedData {
    private static final String FILE = ProjectNemesis.MOD_ID + "_rivals";
    private static final int DATA_VERSION = 2;
    private static final int FALL_OVER_TICKS = 24;
    /** So long a dead one waits after a game, or if nobody is waiting for him. */
    private static final int SOON = 20 * 5;
    /** Up to this distance a place has to be one somebody can walk to, for example in the same house. */
    private static final int WALK_AWAY = 16;

    private final MinecraftServer server;
    private final List<Rival> rivals = new ArrayList<>();
    private final PortalMemory portals = new PortalMemory();
    private final Squads squads;
    private final Directors directors = new Directors(this);
    /** Places for real players. */
    private final int places;
    private boolean everAppeared;
    private long played;
    @Nullable
    private Dreamer dreamer;
    private int lastWords;

    private Rivals(MinecraftServer server) {
        this.server = server;
        this.squads = new Squads(server, this);
        this.places = server.getPlayerList().getMaxPlayers();
    }

    /** Every Nemesis brings his own place, so nobody finds the server full because of them. */
    private void makeRoom() {
        int wanted = this.places + this.bodies().size();
        if (this.server.getPlayerList().maxPlayers != wanted) {
            this.server.getPlayerList().maxPlayers = wanted;
        }
    }

    public static Rivals get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(tag -> load(server, tag), () -> new Rivals(server), FILE);
    }

    public PortalMemory portals() {
        return this.portals;
    }

    /** Teams, orders, treasures and games. */
    public Squads squads() {
        return this.squads;
    }

    /** Who is in director mode. */
    public Directors directors() {
        return this.directors;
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
        return this.summon(level, place, by, this.waiting(Rival.State.AWAY));
    }

    /** One more, no matter who is dead at the moment and will come back by himself. */
    @Nullable
    public NemesisPlayer place(ServerLevel level, Vec3 place) {
        return this.summon(level, place, null, null);
    }

    @Nullable
    private NemesisPlayer summon(ServerLevel level, Vec3 place, @Nullable ServerPlayer by, @Nullable Rival first) {
        Rival rival = first;
        if (rival == null) {
            if (this.active() >= NemesisConfig.MOST_AT_ONCE.get()) {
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
            rival.endPeace(by.getUUID());
        }
        return this.enter(rival, level, place);
    }

    /** Brings back this one who was sent away or is dead. If he is here already, he comes to this place. */
    @Nullable
    public NemesisPlayer call(Rival rival, ServerLevel level, Vec3 place) {
        NemesisPlayer body = this.body(rival);
        if (body != null) {
            if (body.isDeadOrDying()) {
                return null;
            }
            body.nemesisBrain().hunter().navigator().stop();
            body.teleportTo(level, place.x, place.y, place.z, body.getYRot(), 0.0F);
            return body;
        }
        if (rival.state() == Rival.State.DISMISSED && this.active() >= NemesisConfig.MOST_AT_ONCE.get()) {
            return null;
        }
        return this.enter(rival, level, place);
    }

    private long active() {
        return this.rivals.stream().filter(other -> other.state() != Rival.State.DISMISSED).count();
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
        rival.returnsSoon = false;
        this.everAppeared = true;
        // Everybody has to know his name and skin before they see him
        ModNetwork.tellEveryone(this.server, rival);
        NemesisPlayer body = NemesisPlayer.join(this.server, rival, level, place);
        if (place != null) {
            StarterGear.give(body, rival, this.model(rival, body), false);
            rival.fresh = true;
        }
        this.squads.changed();
        return body;
    }

    /**
     * The player whose gear he takes as a measure: whoever he hunts, otherwise the one who is closest.
     *
     * @param body his body if he has one at the moment
     */
    @Nullable
    public ServerPlayer model(Rival rival, @Nullable NemesisPlayer body) {
        Order order = this.squads.orderOf(rival);
        return this.realPlayers().stream().filter(player -> !player.isSpectator()).min(Comparator.comparingDouble(player -> {
            double distance = body == null ? 0.0 : player.level() == body.level() ? player.distanceTo(body) : 1.0E6;
            boolean hunted = order.duty() == Duty.HUNT && !player.isCreative() && (order.target() == null || order.isAbout(player.getUUID()))
                    && !rival.atPeaceWith(player.getUUID(), this.server.overworld().getGameTime());
            return distance + (hunted ? 0.0 : 1.0E7);
        })).orElse(null);
    }

    /** New gear for somebody who is here already, for example at the beginning of a game. */
    public void equip(NemesisPlayer body) {
        StarterGear.give(body, body.rival(), this.model(body.rival(), body), true);
        body.rival().fresh = true;
    }

    /** Changes his body: how large, fast and strong he is. Everybody sees it at once. */
    public void shape(Rival rival, Physique physique) {
        rival.setPhysique(physique);
        rival.disguise(null);
        this.showBody(rival);
        this.setDirty();
    }

    /**
     * Gives him another body for a while.
     *
     * @param physique null and he has his own one again
     */
    public void transform(Rival rival, @Nullable Physique physique) {
        rival.disguise(physique);
        this.showBody(rival);
    }

    private void showBody(Rival rival) {
        NemesisPlayer body = this.body(rival);
        if (body != null) {
            rival.physique().apply(body);
        }
        ModNetwork.tellEveryone(this.server, rival);
    }

    /** Shows everybody who is switched off. */
    public void showState() {
        for (Rival rival : this.rivals) {
            ModNetwork.tellEveryone(this.server, rival);
            NemesisPlayer body = this.body(rival);
            if (body != null) {
                body.refreshDisplayName();
                body.refreshTabListName();
            }
        }
    }

    /** A game is over, so nobody has to wait any longer. */
    public void comeBackSoon(Collection<UUID> players) {
        for (Rival rival : this.rivals) {
            if (rival.state() == Rival.State.AWAY && players.contains(rival.id())) {
                rival.returnsSoon = true;
            }
        }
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
        NemesisPlayer body = this.body(rival);
        rival.diedWhere = body == null ? null : GlobalPos.of(body.level().dimension(), body.blockPosition());
        boolean plays = this.squads.match() != null && this.squads.match().takesPart(rival);
        rival.setState(plays || NemesisConfig.RETURNS.get() ? Rival.State.AWAY : Rival.State.DISMISSED);
        this.setDirty();
    }

    // ------------------------------------------------------------------ Every tick

    public void tick() {
        this.makeRoom();
        this.squads.tick();
        this.directors.tick(this.server);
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
                ServerPlayer model = this.model(rival, body);
                if (model != null && !model.isCreative()) {
                    StarterGear.give(body, rival, model, false);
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
        if (rival.state() != Rival.State.AWAY || this.server.getTickCount() % 20 != 0 || !this.squads.awake(rival)) {
            return;
        }
        long gone = this.server.overworld().getGameTime() - rival.diedAt;
        Match match = this.squads.match();
        if (match != null && match.takesPart(rival)) {
            GlobalPos place = match.returnPlace(rival);
            if (match.mayReturn(rival, gone) && place != null) {
                this.enterNear(rival, place, 3);
            }
            return;
        }
        boolean ready = gone >= NemesisConfig.MIN_RETURN.get() * 20L && !rival.learning(this.server).thinking() || gone >= NemesisConfig.MAX_RETURN.get() * 20L
                || rival.returnsSoon && gone >= SOON;
        if (!ready) {
            return;
        }
        Order order = this.squads.orderOf(rival);
        ServerPlayer prey = this.model(rival, null);
        boolean hunts = order.duty() == Duty.HUNT && prey != null && !prey.isCreative() && !rival.returnsSoon
                && !rival.atPeaceWith(prey.getUUID(), this.server.overworld().getGameTime());
        if (!hunts) {
            GlobalPos place = this.workplace(rival, order);
            if (place != null) {
                this.enterNear(rival, place, 12);
            }
            return;
        }
        this.enterNear(rival, GlobalPos.of(prey.level().dimension(), prey.blockPosition()), NemesisConfig.RETURN_DISTANCE.get());
        PlayerProfile profile = rival.learning(this.server).knowledge().knownPlayer(prey.getUUID());
        if (profile != null && profile.dreams > 0) {
            this.say(rival, "returned", profile.dreams);
        }
    }

    private void enterNear(Rival rival, GlobalPos place, int distance) {
        ServerLevel level = this.server.getLevel(place.dimension());
        if (level != null) {
            this.enter(rival, level, Spots.footing(level, placeNear(level, place.pos(), level.getRandom(), distance)));
        }
    }

    /** Where he is needed: with the one he guards, at the treasure, at the base of his team, or where he has died. */
    @Nullable
    private GlobalPos workplace(Rival rival, Order order) {
        LivingEntity ward = order.duty() == Duty.GUARD ? this.squads.find(order.target()) : null;
        if (ward != null) {
            return GlobalPos.of(ward.level().dimension(), ward.blockPosition());
        }
        if (order.duty() == Duty.PROTECT && !this.squads.treasures().all().isEmpty()) {
            Treasure treasure = this.squads.treasures().byId(order.target());
            return (treasure == null ? this.squads.treasures().all().get(0) : treasure).home();
        }
        Squad squad = this.squads.of(rival);
        if (squad != null && squad.base() != null) {
            return squad.base();
        }
        GlobalPos own = squad == null || !order.duty().aboutTreasure() ? null : this.squads.treasures().all().stream()
                .filter(treasure -> treasure.squad() == squad.id()).map(Treasure::home).findFirst().orElse(null);
        return own != null ? own : order.place() != null ? order.place() : rival.diedWhere;
    }

    private void maybeAppear(List<ServerPlayer> players) {
        if (this.everAppeared || !NemesisConfig.APPEARS_BY_HIMSELF.get() || this.played < NemesisConfig.APPEARS_AFTER.get() * 1200L) {
            return;
        }
        ServerPlayer first = players.get(this.server.overworld().getRandom().nextInt(players.size()));
        if (!first.isSpectator()) {
            ServerLevel level = first.serverLevel();
            this.summon(level, Spots.footing(level, placeNear(level, first.blockPosition(), level.getRandom(), NemesisConfig.RETURN_DISTANCE.get())), first);
        }
    }

    /** A place to stand at about this distance, if possible in land that is loaded already. */
    public static BlockPos placeNear(ServerLevel level, BlockPos center, RandomSource random, int distance) {
        if (distance <= WALK_AWAY && level.isLoaded(center)) {
            BlockPos spot = Spots.near(level, center, distance, random);
            if (spot != null) {
                return spot;
            }
        }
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
        this.directors.stop(this.server);
        this.squads.stop();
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
        tag.put("Squads", this.squads.save());
        tag.putBoolean("EverAppeared", this.everAppeared);
        tag.putLong("Played", this.played);
        return tag;
    }

    public static Rivals load(MinecraftServer server, CompoundTag tag) {
        Rivals rivals = new Rivals(server);
        for (Tag entry : tag.getList("Rivals", Tag.TAG_COMPOUND)) {
            try {
                rivals.rivals.add(Rival.load((CompoundTag) entry));
            } catch (RuntimeException e) {
                ProjectNemesis.LOGGER.error("Skipping a damaged entry of the Nemesis list", e);
            }
        }
        rivals.portals.load(tag.getList("Portals", Tag.TAG_COMPOUND));
        rivals.squads.load(tag.getCompound("Squads"));
        rivals.everAppeared = tag.getBoolean("EverAppeared");
        rivals.played = tag.getLong("Played");
        return rivals;
    }
}

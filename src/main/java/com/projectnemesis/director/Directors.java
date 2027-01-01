package com.projectnemesis.director;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.networking.DirectorStatePacket;
import com.projectnemesis.networking.ModNetwork;
import com.projectnemesis.networking.WatchPacket;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundSetCameraPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Who is in director mode at the moment: a spectator with a menu who sees where everybody is going, looks through their eyes
 * and changes what he likes. Everybody gets back what he had before, his game mode and his place, also if the game ends in
 * between.
 */
public final class Directors {
    /** Where a player has left off, kept with the player himself so nothing is lost after a crash. */
    private static final String MEMORY = ProjectNemesis.MOD_ID + "_director";
    private static final int STATE_TICKS = 4;
    /** The client can only take over the view of somebody it knows. After a long way this takes a moment, so it is told again and again. */
    private static final int REMIND_TICKS = 10;

    private static final class Session {
        /** Through whose eyes he looks, null if he flies around himself. */
        @Nullable
        private UUID watching;
        /** When he began to look through them. Below zero while that one is dead or gone. */
        private int since = -1;
        private final WatchPacket.Memory memory = new WatchPacket.Memory();
    }

    private final Rivals rivals;
    private final Map<UUID, Session> sessions = new HashMap<>();

    public Directors(Rivals rivals) {
        this.rivals = rivals;
    }

    public boolean directs(Player player) {
        return this.sessions.containsKey(player.getUUID());
    }

    /** Through whose eyes somebody looks. */
    @Nullable
    public UUID watching(Player player) {
        Session session = this.sessions.get(player.getUUID());
        return session == null ? null : session.watching;
    }

    // ------------------------------------------------------------------ In and out

    public void enter(ServerPlayer player) {
        if (this.directs(player)) {
            return;
        }
        player.stopRiding();
        if (player.isSleeping()) {
            player.stopSleepInBed(true, true);
        }
        CompoundTag memory = new CompoundTag();
        memory.putString("GameMode", player.gameMode.getGameModeForPlayer().getName());
        memory.putString("Dimension", player.level().dimension().location().toString());
        memory.putDouble("X", player.getX());
        memory.putDouble("Y", player.getY());
        memory.putDouble("Z", player.getZ());
        memory.putFloat("Yaw", player.getYRot());
        memory.putFloat("Pitch", player.getXRot());
        player.getPersistentData().put(MEMORY, memory);
        player.setGameMode(GameType.SPECTATOR);
        this.sessions.put(player.getUUID(), new Session());
        ModNetwork.sendToPlayer(player, DirectorStatePacket.of(player, this.rivals, null));
    }

    /** Back to the game mode he had before. Whoever was not flying before also gets back to where he was. */
    public void leave(ServerPlayer player) {
        Session session = this.sessions.remove(player.getUUID());
        if (session != null && player.getCamera() != player) {
            player.setCamera(player);
        }
        this.restore(player);
        ModNetwork.sendToPlayer(player, DirectorStatePacket.OVER);
    }

    private void restore(ServerPlayer player) {
        CompoundTag memory = player.getPersistentData().getCompound(MEMORY);
        player.getPersistentData().remove(MEMORY);
        if (memory.isEmpty()) {
            return;
        }
        GameType before = GameType.byName(memory.getString("GameMode"), GameType.SURVIVAL);
        MinecraftServer server = player.server;
        ResourceLocation id = ResourceLocation.tryParse(memory.getString("Dimension"));
        ServerLevel level = id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
        boolean flies = before == GameType.CREATIVE || before == GameType.SPECTATOR;
        if (!flies) {
            Vec3 place = new Vec3(memory.getDouble("X"), memory.getDouble("Y"), memory.getDouble("Z"));
            ServerLevel there = level == null ? server.overworld() : level;
            Vec3 spot = level == null ? Vec3.atBottomCenterOf(there.getSharedSpawnPos()) : place;
            player.teleportTo(there, spot.x, spot.y, spot.z, memory.getFloat("Yaw"), memory.getFloat("Pitch"));
            player.resetFallDistance();
        }
        player.setGameMode(before);
        if (flies) {
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
        }
    }

    /** He leaves the game. The next time he comes as what he was. */
    public void loggedOut(ServerPlayer player) {
        if (this.sessions.remove(player.getUUID()) != null) {
            this.restore(player);
        }
    }

    /** After a crash somebody may still be a spectator although nobody directs anything. */
    public void loggedIn(ServerPlayer player) {
        if (!this.directs(player) && player.getPersistentData().contains(MEMORY)) {
            this.restore(player);
        }
    }

    // ------------------------------------------------------------------ Their point of view

    /** @param nemesis null to fly around himself again */
    public void watch(ServerPlayer player, @Nullable UUID nemesis) {
        Session session = this.sessions.get(player.getUUID());
        if (session == null) {
            return;
        }
        session.watching = nemesis;
        session.since = -1;
        session.memory.clear();
        if (nemesis == null && player.getCamera() != player) {
            player.setCamera(player);
        }
    }

    /** Brings somebody to a place from which he has a good view of one of them. */
    public void flyTo(ServerPlayer player, NemesisPlayer body) {
        this.watch(player, null);
        double yaw = Math.toRadians(player.getYRot());
        Vec3 spot = body.position().add(Math.sin(yaw) * 7.0, 5.0, -Math.cos(yaw) * 7.0);
        Vec3 way = body.getEyePosition().subtract(spot.add(0.0, 1.62, 0.0));
        float pitch = (float) -(Mth.atan2(way.y, way.horizontalDistance()) * Mth.RAD_TO_DEG);
        player.teleportTo(body.serverLevel(), spot.x, spot.y, spot.z, player.getYRot(), pitch);
    }

    private void follow(ServerPlayer player, Session session) {
        Rival rival = this.rivals.byId(session.watching);
        NemesisPlayer body = rival == null ? null : this.rivals.body(rival);
        if (rival == null) {
            this.watch(player, null);
            return;
        }
        if (body == null || !body.isAlive()) {
            // He comes back, and then the view does as well
            session.since = -1;
            return;
        }
        boolean sees = player.getCamera() == body;
        if (!sees && session.since >= 0) {
            // He has pressed the key for sneaking, like everywhere else in the game
            this.watch(player, null);
            return;
        }
        if (!sees || body.level() != player.level()) {
            lookThrough(player, body);
            session.since = 0;
        }
        session.since++;
        if (session.since == 3 || session.since % REMIND_TICKS == 0) {
            player.connection.send(new ClientboundSetCameraPacket(body));
        }
        ModNetwork.sendToPlayer(player, WatchPacket.of(body, session.memory));
    }

    /** Also if he is in another dimension, or has just gone through a portal. */
    private static void lookThrough(ServerPlayer player, NemesisPlayer body) {
        if (body.level() != player.level()) {
            // On the way to another dimension the game forgets through whose eyes somebody looks, so first he goes there
            player.teleportTo(body.serverLevel(), body.getX(), body.getY(), body.getZ(), body.getYRot(), body.getXRot());
        }
        player.setCamera(body);
    }

    // ------------------------------------------------------------------ Every tick

    public void tick(MinecraftServer server) {
        if (this.sessions.isEmpty()) {
            return;
        }
        for (UUID id : List.copyOf(this.sessions.keySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) {
                this.sessions.remove(id);
                continue;
            }
            if (!player.isSpectator()) {
                // Somebody has changed his game mode with a command, so he does not want this anymore
                this.sessions.remove(id);
                player.getPersistentData().remove(MEMORY);
                ModNetwork.sendToPlayer(player, DirectorStatePacket.OVER);
                continue;
            }
            Session session = this.sessions.get(id);
            if (session.watching != null) {
                this.follow(player, session);
            }
            if (server.getTickCount() % STATE_TICKS == 0) {
                ModNetwork.sendToPlayer(player, DirectorStatePacket.of(player, this.rivals, session.watching));
            }
        }
    }

    /** The server stops. Everybody is what he was before. */
    public void stop(MinecraftServer server) {
        for (UUID id : List.copyOf(this.sessions.keySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) {
                this.loggedOut(player);
            }
        }
        this.sessions.clear();
    }
}

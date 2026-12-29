package com.projectnemesis.body;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.config.NemesisConfig;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.PlayerMap;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.util.UUID;

/**
 * Keeps the land around him loaded wherever he goes, like the server does for every player. A real player loads as far as
 * the view distance reaches. He needs less to move and to think, so his circle is smaller and costs far less.
 */
final class OwnChunks {
    private static final TicketType<UUID> TICKET = TicketType.create(ProjectNemesis.MOD_ID, UUID::compareTo);

    /** Found by their type, because their names differ between the development environment and the released game. */
    private static final Field PLAYER_MAP = field(ChunkMap.class, PlayerMap.class);
    private static final Field DISTANCE_MANAGER = field(ServerChunkCache.class, DistanceManager.class);

    private final NemesisPlayer player;
    @Nullable
    private ServerLevel level;
    private ChunkPos center = ChunkPos.ZERO;
    private int radius;

    OwnChunks(NemesisPlayer player) {
        this.player = player;
    }

    @Nullable
    private static Field field(Class<?> owner, Class<?> type) {
        for (Field field : owner.getDeclaredFields()) {
            if (type.isAssignableFrom(field.getType())) {
                try {
                    field.setAccessible(true);
                    return field;
                } catch (RuntimeException e) {
                    ProjectNemesis.LOGGER.warn("Cannot reach {} in {}", type.getSimpleName(), owner.getSimpleName(), e);
                    return null;
                }
            }
        }
        ProjectNemesis.LOGGER.warn("{} has no {}, Nemesis loads as many chunks as any player", owner.getSimpleName(), type.getSimpleName());
        return null;
    }

    /** Called every tick from outside, so he can never get stuck in land that is not loaded. */
    void follow() {
        ServerLevel now = this.player.serverLevel();
        ChunkPos position = this.player.chunkPosition();
        // Entities move in chunks that are two steps inside the loaded circle
        int wanted = NemesisConfig.LOADED_CHUNKS.get() + 2;
        if (now != this.level || !position.equals(this.center) || wanted != this.radius) {
            now.getChunkSource().addRegionTicket(TICKET, position, wanted, this.player.getUUID());
            this.release();
            this.level = now;
            this.center = position;
            this.radius = wanted;
        }
        this.replaceVanillaLoading(now);
    }

    void release() {
        if (this.level != null) {
            this.level.getChunkSource().removeRegionTicket(TICKET, this.center, this.radius, this.player.getUUID());
            this.level = null;
        }
    }

    /** Tells the server to treat him like a spectator who does not load land. This has to be repeated in every dimension. */
    private void replaceVanillaLoading(ServerLevel now) {
        if (PLAYER_MAP == null || DISTANCE_MANAGER == null) {
            return;
        }
        try {
            PlayerMap players = (PlayerMap) PLAYER_MAP.get(now.getChunkSource().chunkMap);
            if (!players.ignoredOrUnknown(this.player)) {
                SectionPos section = this.player.getLastSectionPos();
                players.ignorePlayer(this.player);
                ((DistanceManager) DISTANCE_MANAGER.get(now.getChunkSource())).removePlayer(section, this.player);
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}

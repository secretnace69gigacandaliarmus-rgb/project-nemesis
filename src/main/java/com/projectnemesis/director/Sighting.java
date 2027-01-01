package com.projectnemesis.director;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.NemesisBrain;
import com.projectnemesis.hunt.Hunter;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.squad.Captain;
import com.projectnemesis.squad.Mission;
import com.projectnemesis.squad.Route;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * What the director sees of one Nemesis several times per second: where he is, what he does, and where he is going.
 *
 * @param here     he is in the same world as the director, otherwise all the places below are missing
 * @param alive    false while he is dead or has been sent away
 * @param awake    he is switched on
 * @param activity what he does, as the number of {@link Hunter.Activity}
 * @param role     his part in the plan of his team, the number of {@link Captain.Role}, or -1
 * @param target   whom he fights or goes after, null if there is nobody
 * @param goal     where he is going, null if he stays where he is
 * @param path     the places on his way there, as far as he has planned it
 * @param route    the way somebody has drawn for him
 * @param step     the point of this way he goes to now
 */
public record Sighting(UUID id, boolean here, boolean alive, boolean awake, Vec3 place, float health, float most, int food, int activity, int role, boolean fighting, float chance,
                       @Nullable Vec3 target, @Nullable BlockPos goal, List<BlockPos> path, @Nullable Route route, int step) {
    /** More places than this are not needed to draw a line. */
    private static final int MOST_PLACES = 48;

    public static Sighting of(Rival rival, Rivals rivals, ServerPlayer viewer) {
        NemesisPlayer body = rivals.body(rival);
        boolean awake = rivals.squads().awake(rival);
        if (body == null) {
            return new Sighting(rival.id(), false, false, awake, Vec3.ZERO, 0.0F, 20.0F, 0, 0, -1, false, 0.0F, null, null, List.of(), rival.route(), rival.step());
        }
        NemesisBrain brain = body.nemesisBrain();
        Mission mission = brain.mission();
        boolean here = body.level() == viewer.level();
        LivingEntity target = brain.isFighting() ? brain.target() : mission.runs() ? null : brain.prey();
        Vec3 at = target == null || target.level() != body.level() || !awake ? null : target.position();
        boolean goes = here && awake && !brain.isFighting();
        BlockPos goal = goes ? brain.hunter().navigator().goal() : null;
        return new Sighting(rival.id(), here, body.isAlive(), awake, body.position(), body.getHealth(), body.getMaxHealth(), body.getFoodData().getFoodLevel(),
                (awake ? brain.hunter().activity() : Hunter.Activity.OFF).ordinal(), mission.role() == null ? -1 : mission.role().ordinal(), brain.isFighting(),
                brain.isFighting() ? brain.expectation() : 0.0F, here ? at : null, goal, goal == null ? List.of() : corners(brain.hunter().navigator().ahead()), rival.route(), rival.step());
    }

    /** Only the places where the way changes its direction. */
    private static List<BlockPos> corners(List<BlockPos> way) {
        List<BlockPos> corners = new ArrayList<>();
        for (int i = 0; i < way.size() && corners.size() < MOST_PLACES; i++) {
            boolean straight = i > 0 && i < way.size() - 1
                    && way.get(i).subtract(way.get(i - 1)).equals(way.get(i + 1).subtract(way.get(i)));
            if (!straight) {
                corners.add(way.get(i));
            }
        }
        return corners;
    }

    public void write(FriendlyByteBuf buffer) {
        buffer.writeUUID(this.id);
        buffer.writeByte((this.here ? 1 : 0) | (this.alive ? 2 : 0) | (this.awake ? 4 : 0) | (this.fighting ? 8 : 0) | (this.target != null ? 16 : 0) | (this.goal != null ? 32 : 0)
                | (this.route != null ? 64 : 0));
        writeVec(buffer, this.place);
        buffer.writeFloat(this.health);
        buffer.writeFloat(this.most);
        buffer.writeByte(this.food);
        buffer.writeByte(this.activity);
        buffer.writeByte(this.role);
        buffer.writeFloat(this.chance);
        if (this.target != null) {
            writeVec(buffer, this.target);
        }
        if (this.goal != null) {
            buffer.writeBlockPos(this.goal);
            buffer.writeCollection(this.path, FriendlyByteBuf::writeBlockPos);
        }
        if (this.route != null) {
            buffer.writeNbt(this.route.save());
            buffer.writeVarInt(this.step);
        }
    }

    public static Sighting read(FriendlyByteBuf buffer) {
        UUID id = buffer.readUUID();
        int flags = buffer.readByte();
        Vec3 place = readVec(buffer);
        float health = buffer.readFloat();
        float most = buffer.readFloat();
        int food = buffer.readByte();
        int activity = buffer.readByte();
        int role = buffer.readByte();
        float chance = buffer.readFloat();
        Vec3 target = (flags & 16) != 0 ? readVec(buffer) : null;
        BlockPos goal = (flags & 32) != 0 ? buffer.readBlockPos() : null;
        List<BlockPos> path = goal != null ? buffer.readList(FriendlyByteBuf::readBlockPos) : List.of();
        Route route = (flags & 64) != 0 ? Route.load(buffer.readNbt()) : null;
        return new Sighting(id, (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0, place, health, most, food, activity, role, (flags & 8) != 0, chance, target, goal, path, route,
                route != null ? buffer.readVarInt() : 0);
    }

    private static void writeVec(FriendlyByteBuf buffer, Vec3 vec) {
        buffer.writeFloat((float) vec.x);
        buffer.writeFloat((float) vec.y);
        buffer.writeFloat((float) vec.z);
    }

    private static Vec3 readVec(FriendlyByteBuf buffer) {
        return new Vec3(buffer.readFloat(), buffer.readFloat(), buffer.readFloat());
    }
}

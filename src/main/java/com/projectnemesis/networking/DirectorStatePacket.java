package com.projectnemesis.networking;

import com.projectnemesis.client.director.DirectorClient;
import com.projectnemesis.director.Sighting;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.squad.Squad;
import com.projectnemesis.squad.Treasure;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Server to client, several times per second while somebody is in director mode.
 *
 * @param active   false when the mode is over
 * @param watching through whose eyes he looks, null if he flies around himself
 * @param marks    treasures and bases in this world
 */
public record DirectorStatePacket(boolean active, @Nullable UUID watching, List<Sighting> everybody, List<Mark> marks) {
    public static final DirectorStatePacket OVER = new DirectorStatePacket(false, null, List.of(), List.of());

    /**
     * Something that is not alive but matters.
     *
     * @param id   of a treasure, null for a base
     * @param team 0 if it belongs to nobody
     * @param away a treasure that is not at its place at the moment
     */
    public record Mark(@Nullable UUID id, Vec3 place, int team, boolean away) {
        private void write(FriendlyByteBuf buffer) {
            buffer.writeNullable(this.id, FriendlyByteBuf::writeUUID);
            buffer.writeDouble(this.place.x);
            buffer.writeDouble(this.place.y);
            buffer.writeDouble(this.place.z);
            buffer.writeVarInt(this.team);
            buffer.writeBoolean(this.away);
        }

        private static Mark read(FriendlyByteBuf buffer) {
            return new Mark(buffer.readNullable(FriendlyByteBuf::readUUID), new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()), buffer.readVarInt(), buffer.readBoolean());
        }
    }

    public static DirectorStatePacket of(ServerPlayer viewer, Rivals rivals, @Nullable UUID watching) {
        List<Mark> marks = new ArrayList<>();
        for (Treasure treasure : rivals.squads().treasures().all()) {
            Vec3 place = rivals.squads().treasures().position(treasure);
            ServerLevel level = rivals.squads().treasures().level(treasure);
            if (place != null && level == viewer.level()) {
                marks.add(new Mark(treasure.id(), place, treasure.squad(), treasure.state() != Treasure.State.HOME));
            }
        }
        for (Squad squad : rivals.squads().all()) {
            GlobalPos base = squad.base();
            if (base != null && base.dimension() == viewer.level().dimension()) {
                marks.add(new Mark(null, Vec3.atBottomCenterOf(base.pos()), squad.id(), false));
            }
        }
        return new DirectorStatePacket(true, watching, rivals.all().stream().map(rival -> Sighting.of(rival, rivals, viewer)).toList(), marks);
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeBoolean(this.active);
        buffer.writeNullable(this.watching, FriendlyByteBuf::writeUUID);
        buffer.writeCollection(this.everybody, (out, one) -> one.write(out));
        buffer.writeCollection(this.marks, (out, mark) -> mark.write(out));
    }

    public static DirectorStatePacket decode(FriendlyByteBuf buffer) {
        return new DirectorStatePacket(buffer.readBoolean(), buffer.readNullable(FriendlyByteBuf::readUUID), buffer.readList(Sighting::read), buffer.readList(Mark::read));
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> DirectorClient.receive(this));
    }
}

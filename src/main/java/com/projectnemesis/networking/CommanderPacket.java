package com.projectnemesis.networking;

import com.projectnemesis.client.screen.CommanderScreen;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Overview;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server to client: everything about teams, orders and games.
 *
 * @param open   opens the screen of the commander tool. Otherwise it only refreshes the screen that is open already
 * @param select who is selected when it opens, see {@link Group#write}
 */
public record CommanderPacket(CompoundTag overview, boolean open, String select) {
    public static CommanderPacket open(ServerPlayer viewer, Group select) {
        return new CommanderPacket(Overview.write(viewer), true, select.write());
    }

    public static CommanderPacket refresh(ServerPlayer viewer) {
        return new CommanderPacket(Overview.write(viewer), false, "");
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeNbt(this.overview);
        buffer.writeBoolean(this.open);
        buffer.writeUtf(this.select, 64);
    }

    public static CommanderPacket decode(FriendlyByteBuf buffer) {
        CompoundTag tag = buffer.readNbt();
        return new CommanderPacket(tag == null ? new CompoundTag() : tag, buffer.readBoolean(), buffer.readUtf(64));
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> CommanderScreen.receive(this));
    }
}

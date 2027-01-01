package com.projectnemesis.networking;

import com.projectnemesis.client.screen.KitScreen;
import com.projectnemesis.kit.GearKit;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import javax.annotation.Nullable;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Server to client: opens the editor for a starter kit, or for what a Nemesis has with him at the moment.
 *
 * @param name    of the kit or of him
 * @param exists  the kit is saved already, otherwise it is a new one
 * @param nemesis whose inventory it is, null for a kit
 */
public record GearPacket(String name, boolean exists, @Nullable UUID nemesis, ListTag items) {
    public void encode(FriendlyByteBuf buffer) {
        buffer.writeUtf(this.name, 64);
        buffer.writeBoolean(this.exists);
        buffer.writeNullable(this.nemesis, FriendlyByteBuf::writeUUID);
        GearKit.write(buffer, this.items);
    }

    public static GearPacket decode(FriendlyByteBuf buffer) {
        return new GearPacket(buffer.readUtf(64), buffer.readBoolean(), buffer.readNullable(FriendlyByteBuf::readUUID), GearKit.read(buffer));
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> KitScreen.open(this));
    }
}

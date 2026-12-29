package com.projectnemesis.networking;

import com.projectnemesis.client.RivalSkins;
import com.projectnemesis.customization.Appearance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

/** Server to client: how a Nemesis looks and what he is called. */
public record AppearancePacket(UUID id, Appearance appearance) {
    public void encode(FriendlyByteBuf buffer) {
        buffer.writeUUID(this.id);
        buffer.writeNbt(this.appearance.save());
    }

    public static AppearancePacket decode(FriendlyByteBuf buffer) {
        UUID id = buffer.readUUID();
        CompoundTag tag = buffer.readNbt();
        return new AppearancePacket(id, tag == null ? Appearance.DEFAULT : Appearance.load(tag));
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        // The nested lambda keeps client classes away from a dedicated server
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> RivalSkins.learn(this.id, this.appearance));
    }
}

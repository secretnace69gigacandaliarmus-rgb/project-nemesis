package com.projectnemesis.networking;

import com.projectnemesis.client.screen.NemesisEditorScreen;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server to client: open the editor. Name and skin are already known to the client. */
public record OpenEditorPacket(int entityId) {
    public void encode(FriendlyByteBuf buffer) {
        buffer.writeVarInt(this.entityId);
    }

    public static OpenEditorPacket decode(FriendlyByteBuf buffer) {
        return new OpenEditorPacket(buffer.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        // The nested lambda keeps the screen class away from a dedicated server.
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> NemesisEditorScreen.open(this.entityId));
    }
}

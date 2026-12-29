package com.projectnemesis.networking;

import com.projectnemesis.brain.BrainReport;
import com.projectnemesis.client.screen.NemesisEditorScreen;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.rival.Rival;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Server to client: open the editor, or refresh it if it is open already.
 *
 * @param report what his brain page shows, see {@link BrainReport}
 */
public record OpenEditorPacket(UUID id, Appearance appearance, String personality, boolean ownGear, CompoundTag report) {
    public static OpenEditorPacket of(Rival rival, MinecraftServer server) {
        return new OpenEditorPacket(rival.id(), rival.appearance(), rival.personality().name(), rival.gear() != null, BrainReport.write(rival, server));
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeUUID(this.id);
        buffer.writeNbt(this.appearance.save());
        buffer.writeUtf(this.personality, 32);
        buffer.writeBoolean(this.ownGear);
        buffer.writeNbt(this.report);
    }

    public static OpenEditorPacket decode(FriendlyByteBuf buffer) {
        UUID id = buffer.readUUID();
        CompoundTag look = buffer.readNbt();
        String personality = buffer.readUtf(32);
        boolean ownGear = buffer.readBoolean();
        CompoundTag report = buffer.readNbt();
        return new OpenEditorPacket(id, look == null ? Appearance.DEFAULT : Appearance.load(look), personality, ownGear, report == null ? new CompoundTag() : report);
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> NemesisEditorScreen.open(this));
    }
}

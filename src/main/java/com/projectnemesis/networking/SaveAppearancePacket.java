package com.projectnemesis.networking;

import com.projectnemesis.customization.Appearance;
import com.projectnemesis.entity.NemesisEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client to server: new name and skin from the editor. */
public record SaveAppearancePacket(int entityId, Appearance appearance) {
    public void encode(FriendlyByteBuf buffer) {
        buffer.writeVarInt(this.entityId);
        buffer.writeNbt(this.appearance.save());
    }

    public static SaveAppearancePacket decode(FriendlyByteBuf buffer) {
        int entityId = buffer.readVarInt();
        CompoundTag tag = buffer.readNbt();
        return new SaveAppearancePacket(entityId, tag == null ? Appearance.DEFAULT : Appearance.load(tag));
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        ServerPlayer player = context.get().getSender();
        NemesisEntity nemesis = ModNetwork.findEditable(player, this.entityId);
        if (nemesis != null) {
            nemesis.setAppearance(this.appearance);
            player.displayClientMessage(Component.translatable("message.projectnemesis.saved").withStyle(ChatFormatting.GREEN), true);
        } else if (player != null) {
            player.displayClientMessage(Component.translatable("message.projectnemesis.not_saved").withStyle(ChatFormatting.RED), true);
        }
    }
}

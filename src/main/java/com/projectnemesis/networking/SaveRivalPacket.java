package com.projectnemesis.networking;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.plan.Personality;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

/** Client to server: new name, skin and character from the editor. */
public record SaveRivalPacket(UUID id, Appearance appearance, String personality) {
    public void encode(FriendlyByteBuf buffer) {
        buffer.writeUUID(this.id);
        buffer.writeNbt(this.appearance.save());
        buffer.writeUtf(this.personality, 32);
    }

    public static SaveRivalPacket decode(FriendlyByteBuf buffer) {
        UUID id = buffer.readUUID();
        CompoundTag tag = buffer.readNbt();
        return new SaveRivalPacket(id, tag == null ? Appearance.DEFAULT : Appearance.load(tag), buffer.readUtf(32));
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        ServerPlayer player = context.get().getSender();
        Rival rival = ModNetwork.findEditable(player, this.id);
        if (rival != null) {
            rival.setAppearance(this.appearance);
            rival.setPersonality(Personality.byName(this.personality));
            Rivals.get(player.server).setDirty();
            ModNetwork.tellEveryone(player.server, rival);
            NemesisPlayer body = Rivals.get(player.server).body(rival);
            if (body != null) {
                body.refreshDisplayName();
                body.refreshTabListName();
            }
            player.displayClientMessage(Component.translatable("message.projectnemesis.saved").withStyle(ChatFormatting.GREEN), true);
        } else if (player != null) {
            player.displayClientMessage(Component.translatable("message.projectnemesis.not_saved").withStyle(ChatFormatting.RED), true);
        }
    }
}

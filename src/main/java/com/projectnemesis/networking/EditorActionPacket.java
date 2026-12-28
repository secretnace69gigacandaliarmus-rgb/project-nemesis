package com.projectnemesis.networking;

import com.projectnemesis.customization.GearMenu;
import com.projectnemesis.customization.StarterTemplate;
import com.projectnemesis.entity.NemesisEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkHooks;

import java.util.function.Supplier;

/** Client to server: a button of the editor was pressed. */
public record EditorActionPacket(int entityId, Action action) {
    public enum Action {
        OPEN_GEAR,
        USE_FOR_NEW_ONES
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeVarInt(this.entityId);
        buffer.writeEnum(this.action);
    }

    public static EditorActionPacket decode(FriendlyByteBuf buffer) {
        return new EditorActionPacket(buffer.readVarInt(), buffer.readEnum(Action.class));
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        ServerPlayer player = context.get().getSender();
        NemesisEntity nemesis = ModNetwork.findEditable(player, this.entityId);
        if (nemesis == null) {
            return;
        }
        switch (this.action) {
            case OPEN_GEAR -> NetworkHooks.openScreen(player, new SimpleMenuProvider(
                    (id, inventory, viewer) -> new GearMenu(id, inventory, nemesis),
                    // Without its color, which could be unreadable on the light background
                    Component.translatable("menu.projectnemesis.gear", nemesis.getName().getString())));
            case USE_FOR_NEW_ONES -> {
                StarterTemplate.get(player.server).capture(nemesis);
                player.displayClientMessage(Component.translatable("message.projectnemesis.template_saved").withStyle(ChatFormatting.GREEN), true);
            }
        }
    }
}

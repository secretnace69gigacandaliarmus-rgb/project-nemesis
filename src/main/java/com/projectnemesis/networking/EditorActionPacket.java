package com.projectnemesis.networking;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.customization.GearMenu;
import com.projectnemesis.customization.StarterTemplate;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.rival.StarterGear;
import net.minecraft.ChatFormatting;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkHooks;

import java.util.UUID;
import java.util.function.Supplier;

/** Client to server: a button of the editor was pressed. */
public record EditorActionPacket(UUID id, Action action) {
    public enum Action {
        OPEN_GEAR,
        GEAR_LIKE_PREY,
        USE_FOR_NEW_ONES,
        /** Sent again and again while the editor is open, so he waits. */
        STAND_STILL,
        REFRESH,
        SEND_AWAY,
        FORGET
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeUUID(this.id);
        buffer.writeEnum(this.action);
    }

    public static EditorActionPacket decode(FriendlyByteBuf buffer) {
        return new EditorActionPacket(buffer.readUUID(), buffer.readEnum(Action.class));
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        ServerPlayer player = context.get().getSender();
        Rival rival = ModNetwork.findEditable(player, this.id);
        if (rival == null) {
            return;
        }
        Rivals rivals = Rivals.get(player.server);
        NemesisPlayer body = rivals.body(rival);
        switch (this.action) {
            case OPEN_GEAR -> {
                if (body == null || body.level() != player.level() || body.distanceTo(player) > 20.0F) {
                    player.displayClientMessage(Component.translatable("message.projectnemesis.not_here").withStyle(ChatFormatting.RED), true);
                    return;
                }
                body.waitFor(player);
                NetworkHooks.openScreen(player, new SimpleMenuProvider((id, inventory, viewer) -> new GearMenu(id, inventory, body),
                        // Without its color, which could be unreadable on the light background
                        Component.translatable("menu.projectnemesis.gear", rival.name())));
            }
            case GEAR_LIKE_PREY -> {
                rival.setGear(null);
                rivals.setDirty();
                if (body != null) {
                    StarterGear.give(body, rival, rival.playerPrey(player.server, body));
                }
                tell(player, "message.projectnemesis.gear_like_prey");
            }
            case USE_FOR_NEW_ONES -> {
                StarterTemplate.get(player.server).capture(rival);
                tell(player, "message.projectnemesis.template_saved");
            }
            case STAND_STILL -> {
                if (body != null) {
                    body.waitFor(player);
                }
            }
            case REFRESH -> ModNetwork.sendToPlayer(player, OpenEditorPacket.of(rival, player.server));
            case SEND_AWAY -> rivals.dismiss(rival);
            case FORGET -> rivals.forget(rival);
        }
    }

    private static void tell(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable(key).withStyle(ChatFormatting.GREEN), true);
    }
}

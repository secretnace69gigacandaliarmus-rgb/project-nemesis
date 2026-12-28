package com.projectnemesis.networking;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.entity.NemesisEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import javax.annotation.Nullable;

/** Messages between client and server. The server checks every request again, a client is never trusted. */
public final class ModNetwork {
    private static final String PROTOCOL = "1";
    private static final double MAX_EDIT_DISTANCE_SQR = 64.0 * 64.0;

    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ProjectNemesis.id("main"), () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private ModNetwork() {
    }

    public static void register() {
        int id = 0;
        CHANNEL.messageBuilder(OpenEditorPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(OpenEditorPacket::encode).decoder(OpenEditorPacket::decode)
                .consumerMainThread(OpenEditorPacket::handle).add();
        CHANNEL.messageBuilder(SaveAppearancePacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SaveAppearancePacket::encode).decoder(SaveAppearancePacket::decode)
                .consumerMainThread(SaveAppearancePacket::handle).add();
        CHANNEL.messageBuilder(EditorActionPacket.class, id, NetworkDirection.PLAY_TO_SERVER)
                .encoder(EditorActionPacket::encode).decoder(EditorActionPacket::decode)
                .consumerMainThread(EditorActionPacket::handle).add();
    }

    public static void sendToPlayer(ServerPlayer player, Object message) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), message);
    }

    public static void sendToServer(Object message) {
        CHANNEL.sendToServer(message);
    }

    /** The Nemesis a player wants to edit, or null if he is gone, too far away or off limits for this player. */
    @Nullable
    static NemesisEntity findEditable(@Nullable ServerPlayer player, int entityId) {
        if (player != null && player.level().getEntity(entityId) instanceof NemesisEntity nemesis && nemesis.isAlive()
                && nemesis.canBeEditedBy(player) && nemesis.distanceToSqr(player) <= MAX_EDIT_DISTANCE_SQR) {
            return nemesis;
        }
        return null;
    }
}

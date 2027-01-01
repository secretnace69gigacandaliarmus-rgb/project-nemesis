package com.projectnemesis.networking;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.customization.GearMenu;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import javax.annotation.Nullable;
import java.util.UUID;

/** Messages between client and server. The server checks every request again, a client is never trusted. */
public final class ModNetwork {
    private static final String PROTOCOL = "4";

    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ProjectNemesis.id("main"), () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private ModNetwork() {
    }

    public static void register() {
        int id = 0;
        CHANNEL.messageBuilder(AppearancePacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(AppearancePacket::encode).decoder(AppearancePacket::decode)
                .consumerMainThread(AppearancePacket::handle).add();
        CHANNEL.messageBuilder(OpenEditorPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(OpenEditorPacket::encode).decoder(OpenEditorPacket::decode)
                .consumerMainThread(OpenEditorPacket::handle).add();
        CHANNEL.messageBuilder(SaveRivalPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SaveRivalPacket::encode).decoder(SaveRivalPacket::decode)
                .consumerMainThread(SaveRivalPacket::handle).add();
        CHANNEL.messageBuilder(EditorActionPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(EditorActionPacket::encode).decoder(EditorActionPacket::decode)
                .consumerMainThread(EditorActionPacket::handle).add();
        CHANNEL.messageBuilder(CommanderPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(CommanderPacket::encode).decoder(CommanderPacket::decode)
                .consumerMainThread(CommanderPacket::handle).add();
        CHANNEL.messageBuilder(CommandPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(CommandPacket::encode).decoder(CommandPacket::decode)
                .consumerMainThread(CommandPacket::handle).add();
        CHANNEL.messageBuilder(GearPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(GearPacket::encode).decoder(GearPacket::decode)
                .consumerMainThread(GearPacket::handle).add();
        CHANNEL.messageBuilder(SaveGearPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SaveGearPacket::encode).decoder(SaveGearPacket::decode)
                .consumerMainThread(SaveGearPacket::handle).add();
        CHANNEL.messageBuilder(DirectorStatePacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(DirectorStatePacket::encode).decoder(DirectorStatePacket::decode)
                .consumerMainThread(DirectorStatePacket::handle).add();
        CHANNEL.messageBuilder(WatchPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(WatchPacket::encode).decoder(WatchPacket::decode)
                .consumerMainThread(WatchPacket::handle).add();
        CHANNEL.messageBuilder(DirectorPacket.class, id, NetworkDirection.PLAY_TO_SERVER)
                .encoder(DirectorPacket::encode).decoder(DirectorPacket::decode)
                .consumerMainThread(DirectorPacket::handle).add();
    }

    public static void sendToPlayer(ServerPlayer player, Object message) {
        if (!(player instanceof NemesisPlayer)) {
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), message);
        }
    }

    public static void sendToServer(Object message) {
        CHANNEL.sendToServer(message);
    }

    /** Name and skin of a Nemesis, for every client. */
    public static void tellEveryone(MinecraftServer server, Rival rival) {
        AppearancePacket packet = about(server, rival);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            sendToPlayer(player, packet);
        }
    }

    public static void tellAbout(ServerPlayer player) {
        for (Rival rival : Rivals.get(player.server).all()) {
            sendToPlayer(player, about(player.server, rival));
        }
    }

    private static AppearancePacket about(MinecraftServer server, Rival rival) {
        return new AppearancePacket(rival.id(), rival.appearance(), !Rivals.get(server).squads().awake(rival), rival.physique().size());
    }

    /** The Nemesis a player wants to edit, or null if he does not exist or is off limits for this player. */
    @Nullable
    static Rival findEditable(@Nullable ServerPlayer player, UUID id) {
        return player != null && GearMenu.mayEdit(player) ? Rivals.get(player.server).byId(id) : null;
    }
}

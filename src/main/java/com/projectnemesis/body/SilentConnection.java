package com.projectnemesis.body;

import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * The connection of a player without a computer. Everything the server sends to him ends here. Two messages matter,
 * because a real game would react to them: a new speed after a hit, and being kicked.
 */
final class SilentConnection extends Connection {
    private static final double SPEED_UNIT = 8000.0;

    @Nullable
    private NemesisPlayer player;

    SilentConnection() {
        super(PacketFlow.SERVERBOUND);
        // Gives the connection an open channel that leads nowhere
        new EmbeddedChannel(this);
    }

    void belongsTo(NemesisPlayer player) {
        this.player = player;
    }

    @Override
    public void send(Packet<?> packet) {
        this.send(packet, null);
    }

    @Override
    public void send(Packet<?> packet, @Nullable PacketSendListener listener) {
        if (this.player == null) {
            return;
        }
        if (packet instanceof ClientboundSetEntityMotionPacket motion && motion.getId() == this.player.getId()) {
            this.player.serverSetSpeed(new Vec3(motion.getXa() / SPEED_UNIT, motion.getYa() / SPEED_UNIT, motion.getZa() / SPEED_UNIT));
        } else if (packet instanceof ClientboundDisconnectPacket) {
            this.player.kicked();
        }
    }
}

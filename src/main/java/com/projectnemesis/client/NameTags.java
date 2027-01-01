package com.projectnemesis.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix4f;

/** The name above somebody who is larger or smaller than a player: at the right height, and as easy to read as any other. */
final class NameTags {
    private static final double SEEN_FROM = 64.0;

    private NameTags() {
    }

    /** @param size how much everything is scaled at the moment */
    static void draw(Player player, Component name, PoseStack pose, MultiBufferSource buffers, int light, float size) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getEntityRenderDispatcher().distanceToSqr(player) > SEEN_FROM * SEEN_FROM * Math.max(1.0F, size * size)) {
            return;
        }
        pose.pushPose();
        pose.scale(1.0F / size, 1.0F / size, 1.0F / size);
        // Above the head of a giant it needs more room, because one looks up at him
        pose.translate(0.0F, player.getBbHeight() + 0.5F * Math.max(1.0F, size), 0.0F);
        pose.mulPose(minecraft.getEntityRenderDispatcher().cameraOrientation());
        pose.scale(-0.025F, -0.025F, 0.025F);
        Matrix4f matrix = pose.last().pose();
        Font font = minecraft.font;
        float x = -font.width(name) / 2.0F;
        int background = (int) (minecraft.options.getBackgroundOpacity(0.25F) * 255.0F) << 24;
        boolean visible = !player.isDiscrete();
        font.drawInBatch(name, x, 0.0F, 0x20FFFFFF, false, matrix, buffers, visible ? Font.DisplayMode.SEE_THROUGH : Font.DisplayMode.NORMAL, background, light);
        if (visible) {
            font.drawInBatch(name, x, 0.0F, -1, false, matrix, buffers, Font.DisplayMode.NORMAL, 0, light);
        }
        pose.popPose();
    }
}

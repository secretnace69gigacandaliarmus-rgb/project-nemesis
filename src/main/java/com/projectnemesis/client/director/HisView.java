package com.projectnemesis.client.director;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.Legs;
import com.projectnemesis.networking.WatchPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;

import java.util.List;
import java.util.UUID;

/** What belongs to looking through his eyes: his hand, his hotbar, his health, the keys he presses and what he has in mind. */
final class HisView {
    private static final float FOV = 70.0F;

    /** The thing in his hand, and how far he has raised it. */
    private static ItemStack held = ItemStack.EMPTY;
    private static float raised = 1.0F;
    private static float raisedBefore = 1.0F;
    /** Another mod draws its things in a way that does not work here. */
    private static boolean broken;

    private HisView() {
    }

    static void tick() {
        raisedBefore = raised;
        if (!(body() instanceof AbstractClientPlayer player)) {
            return;
        }
        ItemStack now = player.getMainHandItem();
        boolean same = ItemStack.isSameItem(now, held);
        raised = Mth.clamp(raised + (same ? 0.4F : -0.4F), 0.0F, 1.0F);
        if (same || raised <= 0.1F) {
            held = now;
        }
    }

    private static Entity body() {
        UUID id = DirectorClient.state().watching();
        return id == null ? null : DirectorClient.body(id);
    }

    /** The game only draws the hand of the one who sits in front of it, so this does it for him. */
    static void drawHand(GuiGraphics graphics, float partialTick) {
        Minecraft minecraft = Minecraft.getInstance();
        if (broken || !(body() instanceof AbstractClientPlayer player) || minecraft.getCameraEntity() != player || !minecraft.options.getCameraType().isFirstPerson()
                || player.isInvisible() || player.isDeadOrDying()) {
            return;
        }
        graphics.flush();
        RenderSystem.backupProjectionMatrix();
        RenderSystem.clear(256, Minecraft.ON_OSX);
        float ratio = minecraft.getWindow().getWidth() / (float) Math.max(1, minecraft.getWindow().getHeight());
        RenderSystem.setProjectionMatrix(new Matrix4f().setPerspective(FOV * Mth.DEG_TO_RAD, ratio, 0.05F, 100.0F), VertexSorting.DISTANCE_TO_ORIGIN);
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.setIdentity();
        RenderSystem.applyModelViewMatrix();
        minecraft.gameRenderer.lightTexture().turnOnLightLayer();
        PoseStack pose = new PoseStack();
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        int light = minecraft.getEntityRenderDispatcher().getPackedLightCoords(player, partialTick);
        float pitch = Mth.lerp(partialTick, player.xRotO, player.getXRot());
        float swing = player.getAttackAnim(partialTick);
        InteractionHand swings = player.swingingArm == null ? InteractionHand.MAIN_HAND : player.swingingArm;
        float lowered = 1.0F - Mth.lerp(partialTick, raisedBefore, raised);
        try {
            var renderer = minecraft.gameRenderer.itemInHandRenderer;
            renderer.renderArmWithItem(player, partialTick, pitch, InteractionHand.MAIN_HAND, swings == InteractionHand.MAIN_HAND ? swing : 0.0F, held, lowered, pose, buffers, light);
            if (!player.getOffhandItem().isEmpty()) {
                renderer.renderArmWithItem(player, partialTick, pitch, InteractionHand.OFF_HAND, swings == InteractionHand.OFF_HAND ? swing : 0.0F, player.getOffhandItem(), 0.0F, pose, buffers, light);
            }
            buffers.endBatch();
        } catch (RuntimeException e) {
            broken = true;
            ProjectNemesis.LOGGER.error("His hand cannot be drawn, so the view goes without it", e);
        }
        minecraft.gameRenderer.lightTexture().turnOffLightLayer();
        view.popPose();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.restoreProjectionMatrix();
        RenderSystem.clear(256, Minecraft.ON_OSX);
        Lighting.setupFor3DItems();
    }

    /** Where he is aiming. */
    static void drawCrosshair(GuiGraphics graphics, int width, int height) {
        Minecraft minecraft = Minecraft.getInstance();
        if (body() == null || minecraft.getCameraEntity() != body() || !minecraft.options.getCameraType().isFirstPerson()) {
            return;
        }
        int x = width / 2;
        int y = height / 2;
        graphics.fill(x - 5, y - 1, x + 6, y + 2, 0x50000000);
        graphics.fill(x - 1, y - 5, x + 2, y + 6, 0x50000000);
        graphics.fill(x - 4, y, x + 5, y + 1, 0xD0FFFFFF);
        graphics.fill(x, y - 4, x + 1, y + 5, 0xD0FFFFFF);
    }

    /** His hotbar with health and food above it, the same as he would see them. */
    static void drawBelt(GuiGraphics graphics, int width, int height) {
        WatchPacket watch = DirectorClient.watch();
        if (watch == null) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        List<ItemStack> belt = DirectorClient.belt();
        int left = width / 2 - 91;
        int top = height - 24;
        for (int i = 0; i < belt.size(); i++) {
            int x = i < 9 ? left + i * 20 : left - 26;
            graphics.fill(x + 1, top + 1, x + 20, top + 20, 0xA0000000);
            graphics.renderOutline(x, top, 21, 21, i == watch.selected() ? 0xFFFFFFFF : 0x60FFFFFF);
            graphics.renderItem(belt.get(i), x + 2, top + 2);
            graphics.renderItemDecorations(font, belt.get(i), x + 2, top + 2);
        }
        bar(graphics, left, top - 7, 88, watch.health() / Math.max(1.0F, watch.most()), 0xFFE04040);
        bar(graphics, left + 92, top - 7, 88, watch.food() / 20.0F, 0xFFC08040);
        String health = String.format(java.util.Locale.ROOT, watch.extra() > 0.0F ? "%.1f / %.0f  +%.0f" : "%.1f / %.0f", watch.health(), watch.most(), watch.extra());
        graphics.drawString(font, health, left, top - 17, 0xFF8080);
        String food = Integer.toString(watch.food());
        graphics.drawString(font, food, left + 180 - font.width(food), top - 17, 0xE0B080);
        if (watch.air() < 300) {
            bar(graphics, left + 92, top - 21, 88, watch.air() / 300.0F, 0xFF5090F0);
        }
    }

    private static void bar(GuiGraphics graphics, int x, int y, int width, float share, int color) {
        graphics.fill(x, y, x + width, y + 5, 0xA0000000);
        graphics.fill(x + 1, y + 1, x + 1 + Math.round((width - 2) * Mth.clamp(share, 0.0F, 1.0F)), y + 4, color);
    }

    /** The keys he presses, like on a keyboard, and both buttons of the mouse. */
    static void drawKeys(GuiGraphics graphics, int x, int y) {
        WatchPacket watch = DirectorClient.watch();
        if (watch == null) {
            return;
        }
        int keys = watch.keys();
        key(graphics, "W", x + 17, y, 16, (keys & Legs.FORWARD) != 0);
        key(graphics, "A", x, y + 15, 16, (keys & Legs.LEFT) != 0);
        key(graphics, "S", x + 17, y + 15, 16, (keys & Legs.BACK) != 0);
        key(graphics, "D", x + 34, y + 15, 16, (keys & Legs.RIGHT) != 0);
        key(graphics, "_", x, y + 30, 50, (keys & Legs.JUMP) != 0);
        key(graphics, "", x + 54, y, 10, (keys & Legs.ATTACK) != 0);
        key(graphics, "", x + 65, y, 10, (keys & Legs.USE) != 0);
        Font font = Minecraft.getInstance().font;
        if ((keys & Legs.SPRINT) != 0) {
            graphics.drawString(font, Component.translatable("gui.projectnemesis.director.sprints"), x + 54, y + 19, 0xFFFFFF);
        } else if ((keys & Legs.SNEAK) != 0) {
            graphics.drawString(font, Component.translatable("gui.projectnemesis.director.sneaks"), x + 54, y + 19, 0xFFFFFF);
        }
    }

    private static void key(GuiGraphics graphics, String letter, int x, int y, int width, boolean pressed) {
        graphics.fill(x, y, x + width, y + 14, pressed ? 0xE0FFFFFF : 0x80000000);
        Font font = Minecraft.getInstance().font;
        graphics.drawString(font, letter, x + (width - font.width(letter)) / 2 + 1, y + 3, pressed ? 0x101010 : 0xC0C0C0, false);
    }
}

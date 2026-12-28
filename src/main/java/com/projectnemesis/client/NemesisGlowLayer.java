package com.projectnemesis.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.entity.NemesisEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;

/**
 * Eyes and cracks that shine in the dark. They smoulder while he is calm and flare up when he has found a target,
 * which is the player's warning.
 */
public class NemesisGlowLayer extends RenderLayer<NemesisEntity, HumanoidModel<NemesisEntity>> {
    private static final RenderType GLOW = RenderType.eyes(ProjectNemesis.id("textures/entity/nemesis_glow.png"));
    private static final float DEATH_FADE_TICKS = 15.0F;

    public NemesisGlowLayer(RenderLayerParent<NemesisEntity, HumanoidModel<NemesisEntity>> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffers, int packedLight, NemesisEntity entity, float limbSwing,
                       float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        // A player skin has no such places.
        if (entity.isInvisible() || !(this.getParentModel() instanceof NemesisModel)) {
            return;
        }
        float calm = 0.45F + 0.1F * Mth.sin(ageInTicks * 0.07F);
        float fighting = 0.9F + 0.1F * Mth.sin(ageInTicks * 0.35F);
        float glow = Mth.lerp(entity.getCombatStance(partialTick), calm, fighting);
        if (entity.deathTime > 0) {
            glow *= Math.max(0.0F, 1.0F - (entity.deathTime + partialTick) / DEATH_FADE_TICKS);
        }
        VertexConsumer buffer = buffers.getBuffer(GLOW);
        this.getParentModel().renderToBuffer(poseStack, buffer, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, glow, glow, glow, 1.0F);
    }
}

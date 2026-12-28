package com.projectnemesis.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.entity.NemesisEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/** Draws his own look, or a normal player model if he was given a skin. */
public class NemesisRenderer extends HumanoidMobRenderer<NemesisEntity, HumanoidModel<NemesisEntity>> {
    private static final ResourceLocation TEXTURE = ProjectNemesis.id("textures/entity/nemesis.png");
    private static final float SHADOW_RADIUS = 0.5F;
    /** Player models are drawn a little smaller than they are built. */
    private static final float PLAYER_SCALE = 0.9375F;

    /** True while the editor draws its preview, which should not show a name tag. */
    private static boolean drawingPreview;

    private final HumanoidModel<NemesisEntity> ownModel;
    private final SkinnedNemesisModel wideModel;
    private final SkinnedNemesisModel slimModel;

    public NemesisRenderer(EntityRendererProvider.Context context) {
        super(context, new NemesisModel(context.bakeLayer(NemesisModel.LAYER)), SHADOW_RADIUS);
        this.ownModel = this.model;
        this.wideModel = new SkinnedNemesisModel(context.bakeLayer(ModelLayers.PLAYER), false);
        this.slimModel = new SkinnedNemesisModel(context.bakeLayer(ModelLayers.PLAYER_SLIM), true);
        this.addLayer(new NemesisGlowLayer(this));
        this.addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()));
    }

    /** Runs a drawing action without name tags. */
    public static void drawPreview(Runnable action) {
        drawingPreview = true;
        try {
            action.run();
        } finally {
            drawingPreview = false;
        }
    }

    @Override
    public void render(NemesisEntity entity, float yaw, float partialTick, PoseStack poseStack, MultiBufferSource buffers, int packedLight) {
        SkinLoader.Skin skin = loadedSkin(entity);
        if (skin == null) {
            this.model = this.ownModel;
        } else {
            this.model = skin.isSlim(entity.getSkinArms()) ? this.slimModel : this.wideModel;
        }
        boolean rightHanded = entity.getMainArm() == HumanoidArm.RIGHT;
        this.model.rightArmPose = holding(rightHanded ? entity.getMainHandItem() : entity.getOffhandItem());
        this.model.leftArmPose = holding(rightHanded ? entity.getOffhandItem() : entity.getMainHandItem());
        super.render(entity, yaw, partialTick, poseStack, buffers, packedLight);
    }

    private static HumanoidModel.ArmPose holding(ItemStack stack) {
        return stack.isEmpty() ? HumanoidModel.ArmPose.EMPTY : HumanoidModel.ArmPose.ITEM;
    }

    @Override
    protected void scale(NemesisEntity entity, PoseStack poseStack, float partialTick) {
        if (this.model != this.ownModel) {
            poseStack.scale(PLAYER_SCALE, PLAYER_SCALE, PLAYER_SCALE);
        }
    }

    @Override
    protected boolean shouldShowName(NemesisEntity entity) {
        return !drawingPreview && super.shouldShowName(entity);
    }

    @Override
    public ResourceLocation getTextureLocation(NemesisEntity entity) {
        SkinLoader.Skin skin = loadedSkin(entity);
        return skin == null ? TEXTURE : skin.texture();
    }

    @Nullable
    private static SkinLoader.Skin loadedSkin(NemesisEntity entity) {
        SkinLoader.Skin skin = SkinLoader.get(entity.getSkin());
        return skin != null && skin.state() == SkinLoader.State.READY ? skin : null;
    }
}

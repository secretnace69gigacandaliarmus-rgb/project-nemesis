package com.projectnemesis.client;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.entity.NemesisEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;

/**
 * A humanoid with the proportions of a player, so every armor fits, plus the parts that make him recognisable:
 * half a bone mask, one whole and one broken horn, a shoulder plate, a gauntlet and a torn cloak.
 *
 * <p>The numbers in {@link #createLayer()} are also read by {@code tools/make_textures.py}.
 */
public class NemesisModel extends HumanoidModel<NemesisEntity> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(ProjectNemesis.id("nemesis"), "main");

    private static final float CLOAK_Z = 2.4F;
    /** Chest armor is one pixel thick, the cloak has to hang behind it. */
    private static final float CLOAK_Z_OVER_ARMOR = 3.2F;

    private final ModelPart pauldron;
    private final ModelPart gauntlet;
    private final ModelPart tabard;
    private final ModelPart cloak;
    private final ModelPart cloakTail;

    public NemesisModel(ModelPart root) {
        super(root);
        this.pauldron = this.leftArm.getChild("pauldron");
        this.gauntlet = this.rightArm.getChild("gauntlet");
        this.tabard = this.body.getChild("tabard");
        this.cloak = this.body.getChild("cloak");
        this.cloakTail = this.cloak.getChild("cloak_tail");
    }

    public static LayerDefinition createLayer() {
        MeshDefinition mesh = HumanoidModel.createMesh(CubeDeformation.NONE, 0.0F);
        PartDefinition root = mesh.getRoot();

        PartDefinition head = root.addOrReplaceChild("head", CubeListBuilder.create().texOffs(0, 0).addBox(-4.0F, -8.0F, -4.0F, 8.0F, 8.0F, 8.0F), PartPose.ZERO);
        head.addOrReplaceChild("mask", CubeListBuilder.create().texOffs(88, 24).addBox(-1.0F, -7.5F, -4.7F, 5.0F, 8.0F, 1.0F), PartPose.ZERO);
        PartDefinition horn = head.addOrReplaceChild("horn", CubeListBuilder.create().texOffs(104, 0).addBox(-1.0F, -1.0F, 0.0F, 2.0F, 2.0F, 4.0F), PartPose.offsetAndRotation(-4.0F, -6.0F, -2.0F, 0.35F, -0.5F, 0.0F));
        PartDefinition hornMiddle = horn.addOrReplaceChild("horn_middle", CubeListBuilder.create().texOffs(116, 0).addBox(-1.0F, -1.0F, 0.0F, 2.0F, 2.0F, 4.0F, new CubeDeformation(-0.2F)), PartPose.offsetAndRotation(0.0F, 0.0F, 3.4F, 0.55F, 0.25F, 0.0F));
        hornMiddle.addOrReplaceChild("horn_tip", CubeListBuilder.create().texOffs(104, 6).addBox(-0.5F, -0.5F, 0.0F, 1.0F, 1.0F, 4.0F), PartPose.offsetAndRotation(0.0F, 0.0F, 3.4F, 0.5F, 0.3F, 0.0F));
        head.addOrReplaceChild("horn_stump", CubeListBuilder.create().texOffs(114, 6).addBox(-1.0F, -1.0F, 0.0F, 2.0F, 2.0F, 3.0F), PartPose.offsetAndRotation(4.0F, -6.0F, -2.0F, 0.35F, 0.5F, 0.0F));
        root.addOrReplaceChild("hat", CubeListBuilder.create().texOffs(32, 0).addBox(-4.0F, -8.0F, -4.0F, 8.0F, 8.0F, 8.0F, new CubeDeformation(0.4F)), PartPose.ZERO);

        PartDefinition body = root.addOrReplaceChild("body", CubeListBuilder.create().texOffs(16, 16).addBox(-4.0F, 0.0F, -2.0F, 8.0F, 12.0F, 4.0F), PartPose.ZERO);
        body.addOrReplaceChild("plates", CubeListBuilder.create().texOffs(16, 32).addBox(-4.0F, 0.0F, -2.0F, 8.0F, 12.0F, 4.0F, new CubeDeformation(0.35F)), PartPose.ZERO);
        body.addOrReplaceChild("tabard", CubeListBuilder.create().texOffs(84, 12).addBox(-2.0F, 0.0F, -0.5F, 4.0F, 7.0F, 1.0F), PartPose.offset(0.0F, 11.0F, -2.2F));
        PartDefinition cloak = body.addOrReplaceChild("cloak", CubeListBuilder.create().texOffs(64, 24).addBox(-5.0F, 0.0F, 0.0F, 10.0F, 9.0F, 1.0F), PartPose.offset(0.0F, 0.0F, 2.4F));
        cloak.addOrReplaceChild("cloak_tail", CubeListBuilder.create().texOffs(64, 36).addBox(-5.0F, 0.0F, 0.0F, 10.0F, 10.0F, 1.0F), PartPose.offset(0.0F, 9.0F, 0.0F));

        PartDefinition rightArm = root.addOrReplaceChild("right_arm", CubeListBuilder.create().texOffs(40, 16).addBox(-3.0F, -2.0F, -2.0F, 4.0F, 12.0F, 4.0F), PartPose.offset(-5.0F, 2.0F, 0.0F));
        rightArm.addOrReplaceChild("right_sleeve", CubeListBuilder.create().texOffs(40, 32).addBox(-3.0F, -2.0F, -2.0F, 4.0F, 12.0F, 4.0F, new CubeDeformation(0.25F)), PartPose.ZERO);
        rightArm.addOrReplaceChild("gauntlet", CubeListBuilder.create().texOffs(64, 12).addBox(-3.5F, 3.5F, -2.5F, 5.0F, 5.0F, 5.0F, new CubeDeformation(0.1F)), PartPose.ZERO);

        PartDefinition leftArm = root.addOrReplaceChild("left_arm", CubeListBuilder.create().texOffs(32, 48).addBox(-1.0F, -2.0F, -2.0F, 4.0F, 12.0F, 4.0F), PartPose.offset(5.0F, 2.0F, 0.0F));
        leftArm.addOrReplaceChild("left_sleeve", CubeListBuilder.create().texOffs(48, 48).addBox(-1.0F, -2.0F, -2.0F, 4.0F, 12.0F, 4.0F, new CubeDeformation(0.25F)), PartPose.ZERO);
        PartDefinition pauldron = leftArm.addOrReplaceChild("pauldron", CubeListBuilder.create().texOffs(64, 0).addBox(-1.5F, -1.5F, -3.0F, 5.0F, 4.0F, 6.0F), PartPose.offsetAndRotation(0.4F, -1.8F, 0.0F, 0.0F, 0.0F, 0.18F));
        pauldron.addOrReplaceChild("pauldron_lower", CubeListBuilder.create().texOffs(86, 0).addBox(-1.0F, 0.0F, -2.5F, 4.0F, 3.0F, 5.0F), PartPose.offsetAndRotation(0.2F, 2.0F, 0.0F, 0.0F, 0.0F, -0.1F));
        PartDefinition frontSpike = pauldron.addOrReplaceChild("spike_front", CubeListBuilder.create().texOffs(94, 12).addBox(-1.0F, -2.0F, -1.0F, 2.0F, 2.0F, 2.0F), PartPose.offsetAndRotation(2.3F, -1.2F, -1.6F, 0.2F, 0.0F, 0.55F));
        frontSpike.addOrReplaceChild("spike_front_tip", CubeListBuilder.create().texOffs(102, 12).addBox(-0.5F, -2.0F, -0.5F, 1.0F, 2.0F, 1.0F), PartPose.offset(0.0F, -2.0F, 0.0F));
        PartDefinition backSpike = pauldron.addOrReplaceChild("spike_back", CubeListBuilder.create().texOffs(94, 12).addBox(-1.0F, -2.0F, -1.0F, 2.0F, 2.0F, 2.0F), PartPose.offsetAndRotation(2.3F, -1.2F, 1.6F, -0.2F, 0.0F, 0.55F));
        backSpike.addOrReplaceChild("spike_back_tip", CubeListBuilder.create().texOffs(102, 12).addBox(-0.5F, -2.0F, -0.5F, 1.0F, 2.0F, 1.0F), PartPose.offset(0.0F, -2.0F, 0.0F));

        PartDefinition rightLeg = root.addOrReplaceChild("right_leg", CubeListBuilder.create().texOffs(0, 16).addBox(-2.0F, 0.0F, -2.0F, 4.0F, 12.0F, 4.0F), PartPose.offset(-1.9F, 12.0F, 0.0F));
        rightLeg.addOrReplaceChild("right_greave", CubeListBuilder.create().texOffs(0, 32).addBox(-2.0F, 0.0F, -2.0F, 4.0F, 12.0F, 4.0F, new CubeDeformation(0.25F)), PartPose.ZERO);
        PartDefinition leftLeg = root.addOrReplaceChild("left_leg", CubeListBuilder.create().texOffs(16, 48).addBox(-2.0F, 0.0F, -2.0F, 4.0F, 12.0F, 4.0F), PartPose.offset(1.9F, 12.0F, 0.0F));
        leftLeg.addOrReplaceChild("left_greave", CubeListBuilder.create().texOffs(0, 48).addBox(-2.0F, 0.0F, -2.0F, 4.0F, 12.0F, 4.0F, new CubeDeformation(0.25F)), PartPose.ZERO);

        return LayerDefinition.create(mesh, 128, 64);
    }

    @Override
    public void setupAnim(NemesisEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        super.setupAnim(entity, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);
        NemesisPose.apply(this, entity, ageInTicks);
        this.hat.copyFrom(this.head);

        // Extra parts give way to real armor instead of poking through it.
        boolean chestBare = entity.getItemBySlot(EquipmentSlot.CHEST).isEmpty();
        this.pauldron.visible = chestBare;
        this.gauntlet.visible = chestBare;
        this.tabard.visible = entity.getItemBySlot(EquipmentSlot.LEGS).isEmpty();
        this.cloak.z = chestBare ? CLOAK_Z : CLOAK_Z_OVER_ARMOR;

        float flutter = Mth.sin(ageInTicks * 0.09F) * 0.03F;
        float drag = Math.min(limbSwingAmount, 1.0F);
        float gait = Mth.cos(limbSwing * 0.6662F * 2.0F) * 0.06F * drag;
        this.cloak.xRot = 0.08F + 0.45F * drag + flutter + gait - 0.5F * this.body.xRot;
        this.cloakTail.xRot = 0.05F + 0.35F * drag - flutter + gait;
        // The tabard rests on whichever leg is in front.
        this.tabard.xRot = Math.min(0.0F, Math.min(this.rightLeg.xRot, this.leftLeg.xRot)) - this.body.xRot;
    }
}

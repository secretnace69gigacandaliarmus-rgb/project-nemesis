package com.projectnemesis.client;

import com.projectnemesis.entity.NemesisEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;

/** His body language on top of the normal humanoid animation. Shared by his own look and by player skins. */
final class NemesisPose {
    private NemesisPose() {
    }

    static void apply(HumanoidModel<NemesisEntity> model, NemesisEntity entity, float ageInTicks) {
        float stance = entity.getCombatStance(ageInTicks - entity.tickCount);

        // Calm: now and then he tilts his head, as if he were studying something.
        float curiosity = Mth.clamp((Mth.sin(ageInTicks * 0.045F + entity.getId()) - 0.55F) * 4.0F, 0.0F, 1.0F);
        model.head.zRot = 0.3F * curiosity * (1.0F - stance);

        // Fighting: he leans forward, one arm guards, the other is drawn back to strike.
        boolean rightHanded = entity.getMainArm() == HumanoidArm.RIGHT;
        ModelPart weaponArm = rightHanded ? model.rightArm : model.leftArm;
        ModelPart guardArm = rightHanded ? model.leftArm : model.rightArm;
        float side = rightHanded ? 1.0F : -1.0F;
        float strike = Mth.sin(Mth.sqrt(model.attackTime) * Mth.PI);
        model.body.xRot += 0.14F * stance;
        model.rightLeg.z += 1.6F * stance;
        model.leftLeg.z += 1.6F * stance;
        model.rightLeg.yRot += 0.12F * stance;
        model.leftLeg.yRot -= 0.12F * stance;
        weaponArm.xRot -= 0.55F * stance * (1.0F - strike);
        weaponArm.zRot += 0.18F * stance * side;
        guardArm.xRot = Mth.lerp(stance, guardArm.xRot, -0.95F + 0.1F * Mth.cos(ageInTicks * 0.12F));
        guardArm.yRot += 0.45F * stance * side;
    }
}

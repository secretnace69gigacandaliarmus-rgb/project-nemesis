package com.projectnemesis.entity.ai;

import com.projectnemesis.entity.NemesisEntity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;

/**
 * Chases the target and hits it when possible.
 *
 * <p>Unlike the vanilla goal it does not follow a target through walls. When the target is out of sight, Nemesis walks
 * to the spot where he last saw it. If it is not there, he gives up the chase.
 */
public class NemesisMeleeGoal extends MeleeAttackGoal {
    private final NemesisEntity nemesis;

    public NemesisMeleeGoal(NemesisEntity nemesis, double speedModifier) {
        super(nemesis, speedModifier, false);
        this.nemesis = nemesis;
    }

    @Override
    public boolean canUse() {
        LivingEntity target = this.nemesis.getTarget();
        return target != null && this.canSee(target) && super.canUse();
    }

    @Override
    public boolean canContinueToUse() {
        LivingEntity target = this.nemesis.getTarget();
        if (target == null || !target.isAlive() || !EntitySelector.NO_CREATIVE_OR_SPECTATOR.test(target)) {
            return false;
        }
        return this.canSee(target) || !this.nemesis.getNavigation().isDone();
    }

    @Override
    public void tick() {
        LivingEntity target = this.nemesis.getTarget();
        // The vanilla tick looks at the real position of the target. Out of sight he must not know it.
        if (target != null && this.canSee(target)) {
            super.tick();
        }
    }

    @Override
    protected void checkAndPerformAttack(LivingEntity target, double distanceToTargetSqr) {
        this.nemesis.tryMeleeAttack(target);
    }

    private boolean canSee(LivingEntity target) {
        return this.nemesis.getSensing().hasLineOfSight(target);
    }
}

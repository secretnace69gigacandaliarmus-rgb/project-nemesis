package com.projectnemesis.brain;

import com.projectnemesis.brain.fight.FighterState;
import com.projectnemesis.brain.fight.Situation;
import com.projectnemesis.brain.memory.Habit;
import com.projectnemesis.brain.memory.PlayerProfile;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.PotionItem;

/** Watches one player during a fight and counts his habits. Only what really happened ends up in the profile. */
final class HabitObserver {
    private static final int DODGE_TICKS = 8;

    private float recharge = 1.0F;
    private int woundedFor;
    private boolean fled;
    private boolean healed;
    private int hitAt = -1000;
    private boolean waitsForAnswer;
    private int attackedAt = -1000;
    private boolean underAttack;
    private boolean dodged;

    /** Every tick, for things that are over quickly. */
    void tick(Opponent o, FighterState me, int now) {
        PlayerProfile p = o.player;
        FighterState s = o.own;
        double dx = me.x - s.x;
        double dz = me.z - s.z;
        double distance = Math.sqrt(dx * dx + dz * dz);
        if (s.swung && distance < 6.0) {
            p.observe(Habit.AXE, s.held == FighterState.AXE);
            p.observe(Habit.SWORD, s.held == FighterState.SWORD && o.kit.swordDamage > 1.5F);
            p.observe(Habit.FIST, s.held == FighterState.SWORD && o.kit.swordDamage <= 1.5F);
            p.observe(Habit.CRITICAL, !s.onGround && s.fallen > 0.0F && !s.sprinting);
            p.observe(Habit.SPRINT_HIT, s.sprinting);
            p.observe(Habit.FULL_SWING, this.recharge > 0.85F);
            p.observe(Habit.CLOSE_HIT, distance < 2.2);
            p.hitDistance += ((float) distance - p.hitDistance) * 0.05F;
            if (this.waitsForAnswer) {
                p.observe(Habit.HITS_BACK, true);
                this.waitsForAnswer = false;
            }
        }
        this.recharge = s.recharge;
        this.watchDodging(p, s, me, dx / Math.max(1.0E-3, distance), dz / Math.max(1.0E-3, distance), distance, now);
        if (this.waitsForAnswer && now - this.hitAt > 20) {
            p.observe(Habit.HITS_BACK, false);
            this.waitsForAnswer = false;
        }
        boolean wounded = s.health < s.maxHealth * 0.45F && s.health > 0.0F;
        if (wounded) {
            this.woundedFor++;
            this.fled |= o.theirs.myForward < -0.1;
            this.healed |= s.using == FighterState.HEALING;
            if (this.woundedFor == 60) {
                p.observe(Habit.FLEES_WOUNDED, this.fled);
                p.observe(Habit.HEALS_WOUNDED, this.healed);
            }
        } else {
            this.woundedFor = 0;
            this.fled = false;
            this.healed = false;
        }
    }

    /** Every time he comes into reach with a ready weapon: does the player step back or aside, or stay and take it? */
    private void watchDodging(PlayerProfile p, FighterState s, FighterState me, double toMeX, double toMeZ, double distance, int now) {
        if (!this.underAttack && me.recharge > 0.9F && distance > 1.0 && distance < 3.8 && now - this.attackedAt > 20) {
            this.underAttack = true;
            this.dodged = false;
            this.attackedAt = now;
        }
        if (this.underAttack) {
            double away = -(s.vx * toMeX + s.vz * toMeZ);
            double aside = Math.abs(s.vx * toMeZ - s.vz * toMeX);
            this.dodged |= away > 0.12 || aside > 0.16;
            if (this.dodged || now - this.attackedAt >= DODGE_TICKS) {
                p.observe(Habit.DODGES, this.dodged);
                this.underAttack = false;
            }
        }
    }

    /** Every decision step, for things that take time. */
    void step(Opponent o, Situation s) {
        PlayerProfile p = o.player;
        FighterState foe = o.own;
        boolean crossbow = o.entity.getMainHandItem().getItem() instanceof CrossbowItem;
        p.observe(Habit.BOW, foe.using == FighterState.DRAWING && !crossbow);
        p.observe(Habit.CROSSBOW, foe.using == FighterState.DRAWING && crossbow);
        p.observe(Habit.SHIELD, foe.using == FighterState.BLOCKING);
        p.observe(Habit.STRAFE, Math.abs(s.foeLeft) > 0.08);
        p.observe(Habit.JUMP, !foe.onGround);
        p.observe(Habit.ADVANCE, s.foeForward > 0.05);
        p.observe(Habit.RETREAT, s.foeForward < -0.05);
        p.observe(Habit.KEEPS_DISTANCE, s.distance > 5.0);
        p.observe(Habit.HIGH_GROUND, s.up > 0.9);
        p.observe(Habit.IN_WATER, foe.inWater);
        if (foe.using == FighterState.HEALING) {
            p.observe(Habit.USES_POTIONS, o.entity.getUseItem().getItem() instanceof PotionItem);
        }
        p.fightDistance += ((float) Math.min(20.0, s.distance) - p.fightDistance) * 0.005F;
    }

    /** He has hit the player, so the player has neither dodged nor blocked. */
    void iHit(Opponent o, int now) {
        this.hitAt = now;
        this.waitsForAnswer = true;
        if (this.underAttack) {
            o.player.observe(Habit.DODGES, false);
            this.underAttack = false;
        }
        if (o.kit.shield) {
            o.player.observe(Habit.BLOCKS_IN_TIME, false);
        }
    }
}

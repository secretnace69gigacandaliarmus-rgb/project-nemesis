package com.projectnemesis.brain.sense;

import com.projectnemesis.body.Backpack;
import com.projectnemesis.brain.fight.FighterState;
import com.projectnemesis.brain.fight.Kit;
import com.projectnemesis.compat.Firearms;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.TridentItem;
import net.minecraftforge.common.ToolActions;

/** Reads from a living being what the brain wants to know. Nothing in here depends on the kind of mob or on one mod. */
public final class StateReader {
    private boolean started;
    private double lastX;
    private double lastY;
    private double lastZ;
    private double beforeX;
    private double beforeY;
    private double beforeZ;
    private int lastSwing;
    private boolean wasSwinging;

    /** Reads the state of this tick. {@code own} is true for himself, then everything is known exactly. */
    public void read(LivingEntity entity, FighterState s, boolean own) {
        double x = entity.getX();
        double y = entity.getY();
        double z = entity.getZ();
        if (!this.started || Math.abs(x - this.lastX) + Math.abs(y - this.lastY) + Math.abs(z - this.lastZ) > 8.0) {
            // The first look, or a teleport
            this.started = true;
            this.lastX = this.beforeX = x;
            this.lastY = this.beforeY = y;
            this.lastZ = this.beforeZ = z;
        }
        if (entity instanceof Player && !own) {
            // The movement of real players arrives a little irregularly, so two ticks are averaged
            s.vx = (x - this.beforeX) * 0.5;
            s.vy = (y - this.beforeY) * 0.5;
            s.vz = (z - this.beforeZ) * 0.5;
        } else {
            s.vx = x - this.lastX;
            s.vy = y - this.lastY;
            s.vz = z - this.lastZ;
        }
        this.beforeX = this.lastX;
        this.beforeY = this.lastY;
        this.beforeZ = this.lastZ;
        this.lastX = x;
        this.lastY = y;
        this.lastZ = z;

        s.x = x;
        s.y = y;
        s.z = z;
        s.yaw = entity instanceof Player ? entity.getYRot() : entity.getYHeadRot();
        s.pitch = entity.getXRot();
        s.width = entity.getBbWidth();
        s.height = entity.getBbHeight();
        s.eye = entity.getEyeHeight();
        s.onGround = entity.onGround();
        s.inWater = entity.isInWater();
        s.sprinting = entity.isSprinting();
        s.sneaking = entity.isCrouching();
        s.burning = entity.isOnFire();
        s.fallen = entity.fallDistance;
        s.health = entity.getHealth();
        s.maxHealth = entity.getMaxHealth();
        s.absorption = entity.getAbsorptionAmount();
        s.food = entity instanceof Player player && own ? player.getFoodData().getFoodLevel() : 20.0F;
        s.invulnerable = Math.max(0, entity.invulnerableTime - 10);
        this.hands(entity, s, own);
    }

    private void hands(LivingEntity entity, FighterState s, boolean own) {
        ItemStack main = entity.getMainHandItem();
        Firearms firearms = Firearms.get();
        s.held = heldKind(main, entity);
        int before = s.using;
        int usedFor = s.useTicks;
        s.using = FighterState.NOTHING;
        s.useTicks = 0;
        s.fired = false;
        if (s.held == FighterState.GUN) {
            s.using = firearms.reloading(entity) ? FighterState.RELOADING : firearms.aiming(entity) ? FighterState.AIMING : FighterState.NOTHING;
            s.useTicks = s.using != FighterState.NOTHING && s.using == before ? usedFor + 1 : 0;
            s.sights = firearms.sights(entity);
            s.gunWait = own ? firearms.wait(entity) : 0.0F;
            s.fired = firearms.justFired(entity);
            s.loaded = own ? firearms.loaded(main) : 0;
        } else if (entity.isUsingItem()) {
            ItemStack used = entity.getUseItem();
            s.useTicks = entity.getTicksUsingItem();
            if (used.canPerformAction(ToolActions.SHIELD_BLOCK)) {
                s.using = FighterState.BLOCKING;
            } else if (used.getItem() instanceof ProjectileWeaponItem || used.getItem() instanceof TridentItem) {
                s.using = FighterState.DRAWING;
            } else {
                s.using = FighterState.HEALING;
                s.held = entity.getUsedItemHand() == InteractionHand.MAIN_HAND ? FighterState.OTHER : s.held;
            }
        } else if (main.getItem() instanceof CrossbowItem && CrossbowItem.isCharged(main)) {
            s.using = FighterState.DRAWING;
            s.useTicks = CrossbowItem.getChargeDuration(main);
        } else if (entity instanceof Creeper creeper && creeper.getSwellDir() > 0) {
            s.using = FighterState.CHARGING;
            s.useTicks = 10;
        }
        // An arm that has just started to swing
        boolean swings = entity.swinging && (!this.wasSwinging || entity.swingTime < this.lastSwing);
        this.wasSwinging = entity.swinging;
        this.lastSwing = entity.swingTime;
        s.swung = swings;
        if (own && entity instanceof Player player) {
            s.recharge = player.getAttackStrengthScale(0.0F);
            ItemStack shield = player.getOffhandItem();
            s.shieldLock = Backpack.isShield(shield) ? Math.round(player.getCooldowns().getCooldownPercent(shield.getItem(), 0.0F) * 100.0F) : 0;
        } else {
            s.recharge = 1.0F;
            s.shieldLock = 0;
        }
    }

    private static int heldKind(ItemStack stack, LivingEntity entity) {
        if (stack.isEmpty()) {
            return FighterState.SWORD;
        }
        if (Firearms.get().isGun(stack)) {
            return FighterState.GUN;
        }
        if (stack.getItem() instanceof ProjectileWeaponItem || stack.getItem() instanceof TridentItem && !(entity instanceof Player)) {
            return FighterState.BOW;
        }
        if (stack.canPerformAction(ToolActions.AXE_DIG) && !stack.canPerformAction(ToolActions.SWORD_SWEEP)) {
            return FighterState.AXE;
        }
        return stack.isEdible() || stack.getItem() instanceof PotionItem ? FighterState.OTHER : FighterState.SWORD;
    }

    /**
     * Adds what can be seen of someone right now. What he has shown before stays known, so the brain remembers the axe of a
     * player who is holding his bow at the moment.
     */
    public static void lookAt(LivingEntity entity, Kit k) {
        Backpack.worn(entity, k);
        double strength = Backpack.strength(entity);
        ItemStack main = entity.getMainHandItem();
        switch (heldKind(main, entity)) {
            case FighterState.AXE -> {
                k.axeDamage = (float) (Backpack.damage(main) + strength);
                k.axeSpeed = (float) Backpack.speed(main);
            }
            case FighterState.BOW -> {
                Backpack.describeBow(main, k);
                k.arrows = 32;
            }
            case FighterState.GUN -> {
                Firearms.get().describe(main, entity, k.gun);
                k.bullets = k.gun.magazine * 3;
            }
            case FighterState.OTHER -> {
                int heals = Math.max(1, main.getCount());
                k.healAbsorption = 0.0F;
                k.healNeedsHunger = false;
                Backpack.describeHeal(main, k);
                k.heals = Math.min(heals, 8);
            }
            default -> {
                k.swordDamage = (float) (Backpack.damage(main) + strength);
                k.swordSpeed = (float) Backpack.speed(main);
            }
        }
        k.shield = Backpack.isShield(entity.getOffhandItem()) || Backpack.isShield(main);
    }
}

package com.projectnemesis.body;

import com.projectnemesis.brain.fight.Steering;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.Vec3;

/**
 * The movement keys and the mouse. They follow the rules a client enforces on a real player: no sprinting while hungry,
 * while eating or backwards, and slow steps while sneaking or using an item.
 */
public final class Legs {
    private static final float KEY = 1.0F;
    private static final float USING_FACTOR = 0.2F;
    private static final double SINK = 0.04;
    private static final int[] FORWARD_KEY = {1, 1, 0, -1, -1, -1, 0, 1};
    private static final int[] LEFT_KEY = {0, 1, 1, 1, 0, -1, -1, -1};

    // The keys as single bits, for whoever looks over his shoulder
    public static final int FORWARD = 1;
    public static final int LEFT = 2;
    public static final int BACK = 4;
    public static final int RIGHT = 8;
    public static final int JUMP = 16;
    public static final int SPRINT = 32;
    public static final int SNEAK = 64;
    public static final int ATTACK = 128;
    public static final int USE = 256;

    private final ServerPlayer player;
    private int keys;

    public Legs(ServerPlayer player) {
        this.player = player;
    }

    /** The movement keys he presses at the moment. */
    public int keys() {
        return this.keys;
    }

    public void stand() {
        this.press(0, 0, false, false, false);
    }

    /** Presses the keys for this tick. */
    public void press(int forward, int left, boolean jump, boolean sprint, boolean sneak) {
        ServerPlayer p = this.player;
        this.keys = (forward > 0 ? FORWARD : 0) | (forward < 0 ? BACK : 0) | (left > 0 ? LEFT : 0) | (left < 0 ? RIGHT : 0) | (jump ? JUMP : 0)
                | (sprint && forward > 0 ? SPRINT : 0) | (sneak ? SNEAK : 0);
        float factor = KEY;
        if (sneak && !p.getAbilities().flying) {
            factor *= Mth.clamp(0.3F + EnchantmentHelper.getSneakingSpeedBonus(p), 0.0F, 1.0F);
        }
        if (p.isUsingItem() && !p.isPassenger()) {
            factor *= USING_FACTOR;
        }
        p.zza = forward * factor;
        p.xxa = left * factor;
        p.setJumping(jump);
        p.setShiftKeyDown(sneak);
        if (sneak && p.isInWater()) {
            // For real players the client does this
            p.setDeltaMovement(p.getDeltaMovement().add(0.0, -SINK, 0.0));
        }
        boolean runs = sprint && forward > 0 && !sneak && this.canSprint();
        if (runs != p.isSprinting()) {
            p.setSprinting(runs);
        }
    }

    public boolean canSprint() {
        ServerPlayer p = this.player;
        return p.getFoodData().getFoodLevel() > 6 && !p.isUsingItem() && !p.hasEffect(MobEffects.BLINDNESS)
                && (!p.isInWater() || p.isUnderWater());
    }

    /** Presses the keys that lead in a direction of the world, whatever he looks at. */
    public void walk(float direction, boolean jump, boolean sprint, boolean sneak) {
        int key = Math.round(-Mth.wrapDegrees(direction - this.player.getYRot()) / 45.0F) & 7;
        this.press(FORWARD_KEY[key], LEFT_KEY[key], jump, sprint, sneak);
    }

    /** The direction in which this point is. */
    public float yawTo(Vec3 point) {
        return (float) (Mth.atan2(point.z - this.player.getZ(), point.x - this.player.getX()) * Mth.RAD_TO_DEG) - 90.0F;
    }

    public void steer(Steering steering, boolean jump) {
        this.press(steering.forward, steering.left, jump, steering.sprint, false);
    }

    /** Turns the head towards a point, smoothly and with limited speed. */
    public void look(Vec3 point, float speed) {
        Vec3 way = point.subtract(this.player.getEyePosition());
        double flat = Math.sqrt(way.x * way.x + way.z * way.z);
        float yaw = flat < 1.0E-3 ? this.player.getYRot() : (float) (Mth.atan2(way.z, way.x) * Mth.RAD_TO_DEG) - 90.0F;
        float pitch = (float) -(Mth.atan2(way.y, flat) * Mth.RAD_TO_DEG);
        this.turn(yaw, pitch, speed);
    }

    public void turn(float yaw, float pitch, float speed) {
        float yawStep = Mth.clamp(Mth.wrapDegrees(yaw - this.player.getYRot()) * 0.6F, -speed, speed);
        float pitchStep = Mth.clamp((pitch - this.player.getXRot()) * 0.6F, -speed, speed);
        this.face(this.player.getYRot() + yawStep, this.player.getXRot() + pitchStep);
    }

    /** Looks there at once. The brain has already moved the crosshair like a hand would. */
    public void face(float yaw, float pitch) {
        this.player.setYRot(yaw);
        this.player.setXRot(Mth.clamp(pitch, -90.0F, 90.0F));
        this.player.setYHeadRot(yaw);
    }

    /** How far his view is off a point, in degrees. */
    public float offBy(Vec3 point) {
        Vec3 way = point.subtract(this.player.getEyePosition()).normalize();
        return (float) (Math.acos(Mth.clamp(way.dot(this.player.getLookAngle()), -1.0, 1.0)) * Mth.RAD_TO_DEG);
    }
}

package com.projectnemesis.brain.fight;

import java.util.Random;

/** Moves the crosshair like a hand on a mouse: with limited speed and never perfectly still. */
public final class Aim {
    /** How fast he can turn, in degrees per tick. */
    public float speed = 30.0F;
    /** How unsteady the hand is, in degrees. */
    public float jitter = 1.5F;
    private float driftYaw;
    private float driftPitch;

    /** A rifle against the shoulder is steadier than a sword in the hand. */
    private float hold = 1.0F;

    // Where to look
    public float yaw;
    public float pitch;

    /** How much his hand shakes with what he holds, in degrees. */
    public static float shake(FighterState me, float jitter) {
        return jitter * steadiness(me);
    }

    private static float steadiness(FighterState me) {
        return me.held == FighterState.GUN ? 0.65F - 0.2F * me.sights : 1.0F;
    }

    public void hold(FighterState me) {
        this.hold = steadiness(me);
    }

    /** The recoil of one shot. */
    public void kick(FighterState me, float strength, Random random) {
        me.pitch = Math.max(-90.0F, me.pitch - strength * (0.5F + random.nextFloat() * 0.5F));
        me.yaw = Rules.wrapDegrees(me.yaw + strength * (random.nextFloat() - 0.5F));
    }

    public void turn(FighterState me, float wantedYaw, float wantedPitch, Random random) {
        this.driftYaw = this.driftYaw * 0.85F + (float) random.nextGaussian() * this.jitter * this.hold * 0.5F;
        this.driftPitch = this.driftPitch * 0.85F + (float) random.nextGaussian() * this.jitter * this.hold * 0.35F;
        float yawStep = Rules.wrapDegrees(wantedYaw + this.driftYaw - me.yaw) * 0.7F;
        float pitchStep = (wantedPitch + this.driftPitch - me.pitch) * 0.7F;
        me.yaw = Rules.wrapDegrees(me.yaw + Math.max(-this.speed, Math.min(this.speed, yawStep)));
        me.pitch = Math.max(-90.0F, Math.min(90.0F, me.pitch + Math.max(-this.speed, Math.min(this.speed, pitchStep))));
    }

    /**
     * Works out where to look to hit the opponent. He only knows where the opponent was a moment ago, so he guesses
     * where the opponent is now and, for a shot, where the opponent will be when it arrives.
     */
    public void target(FighterState me, FighterState foe, int delay, Kit kit, boolean shooting) {
        double ahead = delay;
        double ex = me.x;
        double ey = me.y + me.eye;
        double ez = me.z;
        double drop = 0.0;
        double carried = 0.0;
        if (shooting && kit.shotDamage > 0.0F) {
            double range = Math.sqrt((foe.x - ex) * (foe.x - ex) + (foe.z - ez) * (foe.z - ez));
            float power = kit.keepsCharge ? 1.0F : Math.min(1.0F, me.useTicks / (float) kit.drawTicks);
            double speed = kit.shotSpeed * Math.max(0.2F, (power * power + 2.0F * power) / 3.0F);
            double flight = range / speed * (1.0 + range / speed * 0.005);
            ahead += Math.min(30.0, flight);
            drop = 0.025 * flight * flight;
            // The arrow keeps his own movement
            carried = flight;
        }
        double x = foe.x + foe.vx * ahead - me.vx * carried;
        double z = foe.z + foe.vz * ahead - me.vz * carried;
        double y = foe.y + (foe.onGround ? 0.0 : foe.vy * Math.min(delay, 3));
        double dx = x - ex;
        double dz = z - ez;
        double aimY = shooting ? y + foe.height * 0.6 + drop : Math.max(y + foe.height * 0.15, Math.min(y + foe.height * 0.85, ey));
        if (dx * dx + dz * dz < 1.0E-4) {
            this.yaw = me.yaw;
        } else {
            this.yaw = Rules.yawTo(dx, dz);
        }
        this.pitch = Rules.pitchTo(dx, aimY - ey, dz);
    }

    /** The same for a gun. Bullets are so fast that the reaction time matters more than their flight. */
    public void gun(FighterState me, FighterState foe, int delay, Gun gun, boolean mob) {
        double ex = me.x;
        double ey = me.y + me.eye;
        double ez = me.z;
        double range = Math.sqrt((foe.x - ex) * (foe.x - ex) + (foe.z - ez) * (foe.z - ez));
        double flight = 1.0 + range / Math.max(1.0, gun.speed);
        double ahead = Math.max(0.0, delay + flight - Rules.bulletLag(mob));
        double dx = foe.x + foe.vx * ahead - ex;
        double dz = foe.z + foe.vz * ahead - ez;
        double y = foe.y + (foe.onGround ? 0.0 : foe.vy * Math.min(ahead, 3.0));
        // Explosions work best at the feet, and the head is only worth it if he can hit it
        double off = Math.toRadians(Math.sqrt(square(Gun.degrees(gun.spread(me.sights))) + square(shake(me, this.jitter) * 0.7))) * range;
        double height = gun.blast > 0.0F ? foe.height * 0.15 : off < 0.16 * (gun.head > 1.05F ? 1.0 : 0.0) ? foe.eye : foe.height * 0.62;
        double drop = 0.5 * 0.15 * (flight - 1.0) * (flight - 1.0);
        this.yaw = dx * dx + dz * dz < 1.0E-4 ? me.yaw : Rules.yawTo(dx, dz);
        this.pitch = Rules.pitchTo(dx, y + height + drop - ey, dz);
    }

    private static double square(double value) {
        return value * value;
    }

    /** Whether the opponent is so close to the crosshair that it is worth a bullet. */
    public boolean onTarget(FighterState me, FighterState foe, Gun gun) {
        double range = Math.max(0.5, Math.sqrt((foe.x - me.x) * (foe.x - me.x) + (foe.z - me.z) * (foe.z - me.z)));
        float scatter = Gun.degrees(gun.spread(me.sights));
        float wide = (float) Math.toDegrees(Math.atan(foe.width * 0.6 / range)) + scatter;
        float high = (float) Math.toDegrees(Math.atan(foe.height * 0.45 / range)) + scatter;
        return Math.abs(Rules.wrapDegrees(this.yaw - me.yaw)) < wide && Math.abs(this.pitch - me.pitch) < high;
    }
}

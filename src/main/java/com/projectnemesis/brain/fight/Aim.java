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

    // Where to look
    public float yaw;
    public float pitch;

    public void turn(FighterState me, float wantedYaw, float wantedPitch, Random random) {
        this.driftYaw = this.driftYaw * 0.85F + (float) random.nextGaussian() * this.jitter * 0.5F;
        this.driftPitch = this.driftPitch * 0.85F + (float) random.nextGaussian() * this.jitter * 0.35F;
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
}

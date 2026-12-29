package com.projectnemesis.brain.fight;

/** The numbers of Minecraft 1.20.1 that decide a fight. */
public final class Rules {
    /** A player hits what is in his crosshair within this distance from his eyes. */
    public static final double REACH = 3.0;
    /**
     * Other players see him this many ticks late, because their game smooths his movement. He has to be in reach there as
     * well, otherwise his hits would seem to come from too far away.
     */
    public static final int SEEN_DELAY = 3;
    /** Ticks between two decisions. */
    public static final int DECISION_TICKS = 2;

    public static final double GRAVITY = 0.08;
    public static final double AIR_DRAG = 0.98;
    public static final double GROUND_FRICTION = 0.546;
    public static final double AIR_FRICTION = 0.91;
    public static final double JUMP = 0.42;
    public static final double WALK = 0.1;
    public static final double SPRINT_FACTOR = 1.3;
    /** Holding a shield, drawing a bow or eating slows a player down this much. */
    public static final double USING_FACTOR = 0.2;
    public static final double SPRINT_SPEED = 0.2806;
    public static final int SHIELD_WARMUP = 5;
    public static final int SHIELD_LOCK = 100;

    private Rules() {
    }

    /**
     * How many ticks ago somebody was at the place where a bullet meets him. The gun mod does this because everybody who
     * shoots sees the others a little late.
     */
    public static double bulletLag(boolean mob) {
        return mob ? 4.5 : 1.5;
    }

    public static float afterArmor(float damage, float armor, float toughness) {
        float weakened = Math.max(armor * 0.2F, Math.min(20.0F, armor - damage / (2.0F + toughness / 4.0F)));
        return damage * (1.0F - weakened / 25.0F);
    }

    public static float afterProtection(float damage, float protection) {
        return damage * (1.0F - Math.max(0.0F, Math.min(20.0F, protection)) / 25.0F);
    }

    public static float taken(float damage, Kit kit) {
        return afterProtection(afterArmor(damage, kit.armor, kit.toughness), kit.protection);
    }

    /** Share of the damage a hit does when the weapon has not recharged completely. */
    public static float chargedShare(float recharge) {
        return 0.2F + recharge * recharge * 0.8F;
    }

    public static float wrapDegrees(float degrees) {
        float wrapped = degrees % 360.0F;
        if (wrapped >= 180.0F) {
            wrapped -= 360.0F;
        }
        if (wrapped < -180.0F) {
            wrapped += 360.0F;
        }
        return wrapped;
    }

    public static float yawTo(double dx, double dz) {
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    public static float pitchTo(double dx, double dy, double dz) {
        return (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
    }

    /**
     * Distance along a line of sight to a hitbox, or -1 if the line misses it.
     */
    public static double ray(double px, double py, double pz, float yaw, float pitch,
                             double x, double y, double z, double width, double height) {
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        double cos = Math.cos(pitchRad);
        double dx = -Math.sin(yawRad) * cos;
        double dy = -Math.sin(pitchRad);
        double dz = Math.cos(yawRad) * cos;
        double half = width * 0.5;
        double near = 0.0;
        double far = 1.0E6;
        double[] range = {near, far};
        if (!clip(range, px, dx, x - half, x + half) || !clip(range, py, dy, y, y + height) || !clip(range, pz, dz, z - half, z + half)) {
            return -1.0;
        }
        return range[0];
    }

    private static boolean clip(double[] range, double p, double d, double min, double max) {
        if (Math.abs(d) < 1.0E-9) {
            return p >= min && p <= max;
        }
        double t1 = (min - p) / d;
        double t2 = (max - p) / d;
        range[0] = Math.max(range[0], Math.min(t1, t2));
        range[1] = Math.min(range[1], Math.max(t1, t2));
        return range[0] <= range[1];
    }
}

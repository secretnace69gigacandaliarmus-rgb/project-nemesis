package com.projectnemesis.brain.fight;

/**
 * Running averages of how an opponent fights. They fade within about ten seconds, so he notices within one fight when
 * somebody changes his style.
 */
public final class HabitMeter {
    public static final int CLOSING = 0;
    public static final int STRAFING = 1;
    public static final int SIDE_SWITCH = 2;
    public static final int AIRBORNE = 3;
    public static final int SPRINTING = 4;
    public static final int BLOCKING = 5;
    public static final int DRAWING = 6;
    public static final int HEALING = 7;
    public static final int SWINGING = 8;
    public static final int SWING_DISTANCE = 9;
    public static final int DISTANCE = 10;
    public static final int FACING = 11;
    public static final int SWING_RECHARGE = 12;
    public static final int SWING_FALLING = 13;
    public static final int COUNT = 14;

    private static final float FADE = 0.012F;
    private static final float SWING_FADE = 0.15F;

    public final float[] values = new float[COUNT];
    private int lastSide;

    public HabitMeter() {
        this.reset();
    }

    public void reset() {
        java.util.Arrays.fill(this.values, 0.0F);
        this.values[SWING_DISTANCE] = 0.35F;
        this.values[DISTANCE] = 0.5F;
        this.values[FACING] = 0.5F;
        this.values[SWING_RECHARGE] = 0.7F;
        this.lastSide = 0;
    }

    public void set(HabitMeter other) {
        System.arraycopy(other.values, 0, this.values, 0, COUNT);
        this.lastSide = other.lastSide;
    }

    /** One decision step. */
    public void observe(double forward, double left, FighterState foe, double distance, float angle, boolean swung, float recharge) {
        double speed = Math.sqrt(forward * forward + left * left);
        this.fade(CLOSING, speed < 0.03 ? 0.0F : (float) (forward / speed), FADE);
        this.fade(STRAFING, (float) Math.min(1.0, Math.abs(left) / 0.2), FADE);
        int side = left > 0.05 ? 1 : left < -0.05 ? -1 : 0;
        boolean switched = side != 0 && this.lastSide != 0 && side != this.lastSide;
        if (side != 0) {
            this.lastSide = side;
        }
        this.fade(SIDE_SWITCH, switched ? 10.0F : 0.0F, FADE);
        this.fade(AIRBORNE, foe.onGround ? 0.0F : 1.0F, FADE);
        this.fade(SPRINTING, foe.sprinting ? 1.0F : 0.0F, FADE);
        this.fade(BLOCKING, foe.using == FighterState.BLOCKING ? 1.0F : 0.0F, FADE);
        this.fade(DRAWING, foe.using == FighterState.DRAWING ? 1.0F : 0.0F, FADE);
        this.fade(HEALING, foe.using == FighterState.HEALING ? 1.0F : 0.0F, FADE);
        this.fade(SWINGING, swung ? 6.0F : 0.0F, FADE);
        this.fade(DISTANCE, (float) Math.min(2.0, distance / 8.0), FADE);
        this.fade(FACING, angle < 45.0F ? 1.0F : 0.0F, FADE);
        if (swung) {
            this.fade(SWING_DISTANCE, (float) Math.min(1.5, distance / 8.0), SWING_FADE);
            this.fade(SWING_RECHARGE, recharge, SWING_FADE);
            this.fade(SWING_FALLING, foe.onGround ? 0.0F : 1.0F, SWING_FADE);
        }
    }

    private void fade(int index, float value, float share) {
        this.values[index] += (value - this.values[index]) * share;
    }
}

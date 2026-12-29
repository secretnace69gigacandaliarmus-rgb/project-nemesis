package com.projectnemesis.brain.memory;

import net.minecraft.nbt.CompoundTag;

/**
 * How dangerous somebody has really been: the damage he took for the damage he dealt. The latest fights count most. In his
 * imagination every opponent has to be as dangerous as that, otherwise he would practice against somebody who does not exist.
 */
public final class Danger {
    public static final float UNKNOWN = -1.0F;
    private static final double FADE = 0.8;
    /** Keeps a single fight from saying too much. */
    private static final double DOUBT = 3.0;

    private double dealt;
    private double taken;

    /**
     * One real fight.
     *
     * @param dealt what he took from the other one, as if that one had 20 health
     * @param taken what the other one took from him
     */
    public void add(double dealt, double taken) {
        this.dealt = this.dealt * FADE + Math.max(0.0, dealt);
        this.taken = this.taken * FADE + Math.max(0.0, taken);
    }

    /** 1 if both do the same damage, more if the other one is better. */
    public float ratio() {
        return this.dealt + this.taken < 1.0 ? UNKNOWN : (float) ((this.taken + DOUBT) / (this.dealt + DOUBT));
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putDouble("Dealt", this.dealt);
        tag.putDouble("Taken", this.taken);
        return tag;
    }

    void load(CompoundTag tag) {
        double dealt = tag.getDouble("Dealt");
        double taken = tag.getDouble("Taken");
        if (Double.isFinite(dealt) && Double.isFinite(taken) && dealt >= 0.0 && taken >= 0.0) {
            this.dealt = dealt;
            this.taken = taken;
        }
    }
}

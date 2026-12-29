package com.projectnemesis.hunt;

import net.minecraft.core.BlockPos;

import javax.annotation.Nullable;

/**
 * Notices when he does not get any closer. Then he thinks longer about the way, and at last he digs, wherever he is. As
 * long as he makes progress he does neither, because both take time.
 */
final class Patience {
    static final int MAX_LEVEL = 3;
    private static final int TICKS = 140;
    private static final double PROGRESS = 2.0;
    /** Whoever has come this far is not stuck, for example because he runs after somebody who runs away. */
    private static final double FAR = 28.0;
    /** After so much progress in one piece the hard part is over. */
    private static final double RELIEF = 20.0;
    /** How far he goes away from a place that led nowhere, a bit farther every time. */
    private static final int AWAY = 14;

    @Nullable
    private BlockPos goal;
    @Nullable
    private BlockPos anchor;
    private double closest;
    private double relief;
    private int waited;
    private int level;
    @Nullable
    private BlockPos deadEnd;
    private int away;

    /** Once per tick while he is on his way. */
    void watch(BlockPos position, BlockPos target, int ticks) {
        double distance = distance(position, target);
        if (this.goal == null || this.anchor == null || this.goal.distSqr(target) > 32.0 * 32.0) {
            this.goal = target;
            this.anchor = position;
            this.closest = distance;
            this.waited = 0;
            this.relax();
            return;
        }
        this.waited += ticks;
        if (distance < this.closest - PROGRESS || this.anchor.distSqr(position) > FAR * FAR) {
            this.closest = Math.min(this.closest, distance);
            this.anchor = position;
            this.waited = 0;
            if (this.level > 0 && distance < this.relief - RELIEF) {
                this.relax();
            }
        } else if (this.waited > TICKS * (1 + this.level)) {
            this.raise(position, target);
        }
    }

    /** He has a new goal. */
    void forget() {
        this.goal = null;
        this.relax();
    }

    private void relax() {
        this.level = 0;
        this.deadEnd = null;
        this.away = 0;
    }

    /** There was no way at all, so waiting any longer is pointless. */
    void raise(BlockPos position, BlockPos target) {
        double distance = distance(position, target);
        if (this.level >= MAX_LEVEL - 1) {
            // Even digging did not help, for example at the end of a bridge without any blocks left
            this.deadEnd = this.deadEnd == null ? position : this.deadEnd;
            this.away += AWAY;
        }
        this.level = Math.min(MAX_LEVEL, this.level + 1);
        this.goal = target;
        this.anchor = position;
        this.waited = 0;
        this.closest = distance;
        this.relief = distance;
    }

    /** 0 he is getting on, 1 he thinks longer, 2 he also digs far away from the goal, 3 he tries his luck somewhere else. */
    int level() {
        return this.level;
    }

    /** Whether he has given up on this place. */
    boolean avoids(int x, int y, int z) {
        if (this.deadEnd == null) {
            return false;
        }
        int dx = x - this.deadEnd.getX();
        int dy = y - this.deadEnd.getY();
        int dz = z - this.deadEnd.getZ();
        return dx * dx + dy * dy + dz * dz < this.away * this.away;
    }

    private static double distance(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz) + 1.5 * Math.abs(a.getY() - b.getY());
    }
}

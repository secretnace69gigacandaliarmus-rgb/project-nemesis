package com.projectnemesis.hunt;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * Notices when he wants to get somewhere but does not get on, and helps him out. The reason does not matter: he may stand in front
 * of something he does not understand, or something pushes him back again and again.
 */
final class Impasse {
    private static final int EVERY = 20;
    /** Ticks without any movement after which he goes a few steps to the side, then digs, and at last is put somewhere else. */
    private static final int STEP_ASIDE = 160;
    private static final int DIG_OUT = 400;
    private static final int HELPLESS = 700;
    /** Ticks after which he does something else although he moves, because he always stays in the same circle and comes no closer. */
    private static final int IN_CIRCLES = 300;
    private static final double CIRCLE = 4.0;
    private static final double CLOSER = 2.0;

    private final NemesisPlayer player;
    private final Navigator navigator;
    /** Where he was a second ago, and for how long he has not moved since. */
    private Vec3 restedAt = Vec3.ZERO;
    private int still;
    /** The middle of the circle, how close he has come to his goal there, and for how long he has not left it. */
    private Vec3 middle = Vec3.ZERO;
    private double closest;
    private int circling;
    /** A few steps to the side, because something does not work. */
    @Nullable
    private BlockPos aside;
    private int asideUntil;

    Impasse(NemesisPlayer player, Navigator navigator) {
        this.player = player;
        this.navigator = navigator;
    }

    /** For how many ticks he has wanted to get somewhere without moving at all. */
    int still() {
        return this.still;
    }

    /** Walks a few steps to the side if that is what he has decided to do. Returns false if he can do what he wants. */
    boolean stepsAside() {
        if (this.aside == null || this.player.tickCount >= this.asideUntil || Hunter.cell(this.player).closerThan(this.aside, 1.5)) {
            this.aside = null;
            return false;
        }
        this.navigator.walkTo(this.aside, 1.0, true);
        return true;
    }

    /** Every tick, after he has done something. */
    void watch() {
        if (this.player.tickCount % EVERY != 0) {
            return;
        }
        this.watchStanding();
        this.watchCircling();
    }

    private void watchStanding() {
        boolean tries = this.navigator.isAsked() && !this.navigator.isWorking();
        boolean moved = this.player.position().distanceToSqr(this.restedAt) >= 0.5;
        this.restedAt = this.player.position();
        this.still = tries && !moved ? this.still + EVERY : 0;
        if (this.still == 0) {
            return;
        }
        if (this.still % STEP_ASIDE == 0) {
            this.stepAside(4.0);
        }
        if (this.still == DIG_OUT) {
            // Not even that has helped
            this.navigator.digOut();
        }
        if (this.still >= HELPLESS) {
            this.still = 0;
            this.putSomewhereElse();
        }
    }

    private void watchCircling() {
        BlockPos goal = this.navigator.goal();
        if (goal == null) {
            this.circling = Math.max(0, this.circling - EVERY);
            return;
        }
        double distance = Math.sqrt(goal.distToCenterSqr(this.player.position()));
        if (this.player.position().distanceTo(this.middle) > CIRCLE || distance < this.closest - CLOSER) {
            this.middle = this.player.position();
            this.closest = distance;
            this.circling = 0;
            return;
        }
        // Digging through stone without a pickaxe takes long, but it leads somewhere
        this.circling += this.navigator.isWorking() ? EVERY / 4 : EVERY;
        if (this.circling >= IN_CIRCLES) {
            this.circling = 0;
            this.stepAside(CIRCLE * 2.0);
        }
    }

    private void stepAside(double distance) {
        this.navigator.startOver();
        this.aside = Spots.near(this.player.serverLevel(), Hunter.cell(this.player), distance, this.player.getRandom());
        this.asideUntil = this.player.tickCount + (int) (distance * 15.0);
    }

    private void putSomewhereElse() {
        ServerLevel level = this.player.serverLevel();
        BlockPos here = Hunter.cell(this.player);
        Spots.around(level, here, 5.0).stream().filter(spot -> !spot.equals(here)).findFirst().ifPresent(spot -> {
            Vec3 place = Spots.footing(level, spot);
            ProjectNemesis.LOGGER.debug("{} was stuck at {}", this.player.getGameProfile().getName(), this.player.position());
            this.player.teleportTo(level, place.x, place.y, place.z, this.player.getYRot(), this.player.getXRot());
        });
    }
}

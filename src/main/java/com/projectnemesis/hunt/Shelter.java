package com.projectnemesis.hunt;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.sense.Surveyor;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.squad.Squads;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import javax.annotation.Nullable;

/**
 * A hole in the ground, for the time while something rages on the surface that nobody can fight or outrun, for example a
 * wave or a tornado of another mod. He digs down, closes the hole above his head, waits, and comes out again.
 */
public final class Shelter {
    private static final int DEPTH = 12;
    /** What falls from the sky makes craters, and the ground above him gets thinner with every one of them. */
    private static final int DEPTH_BELOW_CRATERS = 18;
    /** Less than this helps nobody. */
    private static final int MIN_DEPTH = 5;
    /** So much further down if something reaches him in his hole, and where it is enough. */
    private static final int DEEPER = 6;
    private static final int DEEPEST = 30;
    /** Into a deeper cave he does not jump. */
    private static final int MAX_DROP = 4;
    /** Falling down one block and looking at the next one. */
    private static final double TICKS_PER_BLOCK = 7.0;

    private final BlockPos top;
    private final BlockPos bottom;
    private boolean over;

    private Shelter(BlockPos top, BlockPos bottom) {
        this.top = top;
        this.bottom = bottom;
    }

    /**
     * Looks at the ground below his feet.
     *
     * @param time    ticks until he has to be done. If there is not enough time for a deep hole, it gets less deep.
     * @param craters whatever it is, it comes from above and breaks the ground
     * @return null if the ground is too hard or too wet, or if there is no time at all
     */
    @Nullable
    static Shelter below(NemesisPlayer body, double time, boolean craters) {
        if (!NemesisConfig.DIGGING.get() || !body.onGround()) {
            return null;
        }
        BlockPos top = Hunter.cell(body);
        BlockPos bottom = bottom(body, top, MIN_DEPTH, craters ? DEPTH_BELOW_CRATERS : DEPTH, time);
        return bottom == null ? null : new Shelter(top, bottom);
    }

    /** The same hole, but further down, because something has reached him in there. Null if the ground does not allow it or it has been enough. */
    @Nullable
    Shelter deeper(NemesisPlayer body) {
        if (this.over || this.top.getY() - this.bottom.getY() > DEEPEST - DEEPER) {
            return null;
        }
        BlockPos next = bottom(body, this.bottom, 2, DEEPER, Double.MAX_VALUE);
        return next == null ? null : new Shelter(this.top, next);
    }

    /** As deep as he can get straight down from here, at least and at most so many blocks. */
    @Nullable
    private static BlockPos bottom(NemesisPlayer body, BlockPos from, int least, int most, double time) {
        ServerLevel level = body.serverLevel();
        var treasures = Squads.get(body.server).treasures().places(level);
        BlockPos deepest = null;
        double ticks = 0.0;
        int drop = 0;
        for (int down = 1; down <= most; down++) {
            BlockPos pos = from.below(down);
            BlockState state = level.getBlockState(pos);
            if (level.isOutsideBuildHeight(pos) || wet(level, pos) || state.hasBlockEntity() || treasures.contains(pos)) {
                break;
            }
            boolean free = state.getCollisionShape(level, pos).isEmpty();
            double dig = free ? 0.0 : body.hands().backpack().digTicks(state, state.getDestroySpeed(level, pos));
            ticks += dig + TICKS_PER_BLOCK;
            drop = free ? drop + 1 : 0;
            if (dig < 0.0 || ticks > time || drop > MAX_DROP) {
                break;
            }
            BlockPos floor = pos.below();
            boolean stands = !level.getBlockState(floor).getCollisionShape(level, floor).isEmpty() && !Surveyor.hurts(level.getBlockState(floor));
            if (down >= least && stands) {
                deepest = pos;
            }
        }
        return deepest;
    }

    private static boolean wet(ServerLevel level, BlockPos pos) {
        for (Direction side : Direction.values()) {
            if (!level.getFluidState(pos.relative(side)).isEmpty()) {
                return true;
            }
        }
        return !level.getFluidState(pos).isEmpty();
    }

    /** Where he has to go now: down, or up again when it is over. */
    public BlockPos goal() {
        return this.over ? this.top : this.bottom;
    }

    public BlockPos top() {
        return this.top;
    }

    public boolean isOver() {
        return this.over;
    }

    void over(boolean now) {
        this.over = now;
    }

    /** He stands at the bottom of it. */
    public boolean reached(NemesisPlayer body) {
        return !this.over && body.onGround() && Hunter.cell(body).equals(this.bottom);
    }

    /** He is back on the surface, wherever that is by now: most of the land around him is not higher than his feet. */
    boolean left(NemesisPlayer body) {
        if (body.getY() > this.top.getY() - 0.6) {
            return true;
        }
        int lower = 0;
        for (int i = 0; i < 8; i++) {
            double angle = Math.PI * i / 4.0;
            int x = body.getBlockX() + (int) Math.round(Math.cos(angle) * 3.0);
            int z = body.getBlockZ() + (int) Math.round(Math.sin(angle) * 3.0);
            lower += body.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) < body.getY() + 0.6 ? 1 : 0;
        }
        return lower >= 5;
    }

    /**
     * Closes the hole above his head, if he has something to do it with.
     *
     * @return whether it is closed
     */
    public static boolean close(NemesisPlayer body) {
        if (isClosed(body)) {
            return true;
        }
        BlockPos lid = Hunter.cell(body).above(2);
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos wall = lid.relative(side);
            if (body.level().getBlockState(wall).isFaceSturdy(body.level(), wall, side.getOpposite())) {
                body.hands().place(wall, side.getOpposite());
                break;
            }
        }
        return isClosed(body);
    }

    /** Something solid is above his head. */
    static boolean isClosed(NemesisPlayer body) {
        BlockPos lid = Hunter.cell(body).above(2);
        return !body.level().getBlockState(lid).getCollisionShape(body.level(), lid).isEmpty();
    }
}

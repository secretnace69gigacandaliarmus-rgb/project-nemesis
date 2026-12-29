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
    private static final int DEPTH = 8;
    /** Less than this helps nobody. */
    private static final int MIN_DEPTH = 5;
    /** Falling down one block and looking at the next one. */
    private static final double TICKS_PER_BLOCK = 7.0;

    private final BlockPos top;
    private final BlockPos bottom;
    private boolean over;

    private Shelter(BlockPos top, BlockPos bottom) {
        this.top = top;
        this.bottom = bottom;
    }

    /** Looks at the ground below his feet. Null if it is too hard or too wet, or if he would not be done in time. */
    @Nullable
    static Shelter below(NemesisPlayer body, double time) {
        if (!NemesisConfig.DIGGING.get() || !body.onGround()) {
            return null;
        }
        ServerLevel level = body.serverLevel();
        BlockPos top = Hunter.cell(body);
        var treasures = Squads.get(body.server).treasures().places(level);
        BlockPos deepest = null;
        double ticks = 0.0;
        for (int down = 1; down <= DEPTH; down++) {
            BlockPos pos = top.below(down);
            BlockState state = level.getBlockState(pos);
            if (level.isOutsideBuildHeight(pos) || wet(level, pos) || state.hasBlockEntity() || treasures.contains(pos)) {
                break;
            }
            double dig = state.getCollisionShape(level, pos).isEmpty() ? 0.0 : body.hands().backpack().digTicks(state, state.getDestroySpeed(level, pos));
            ticks += dig + TICKS_PER_BLOCK;
            if (dig < 0.0 || ticks > time) {
                break;
            }
            BlockPos floor = pos.below();
            boolean stands = !level.getBlockState(floor).getCollisionShape(level, floor).isEmpty() && !Surveyor.hurts(level.getBlockState(floor));
            if (down >= MIN_DEPTH && stands) {
                deepest = pos;
            }
        }
        return deepest == null ? null : new Shelter(top, deepest);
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
        BlockPos lid = Hunter.cell(body).above(2);
        if (closed(body, lid)) {
            return true;
        }
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos wall = lid.relative(side);
            if (body.level().getBlockState(wall).isFaceSturdy(body.level(), wall, side.getOpposite())) {
                body.hands().place(wall, side.getOpposite());
                break;
            }
        }
        return closed(body, lid);
    }

    private static boolean closed(NemesisPlayer body, BlockPos lid) {
        return !body.level().getBlockState(lid).getCollisionShape(body.level(), lid).isEmpty();
    }
}

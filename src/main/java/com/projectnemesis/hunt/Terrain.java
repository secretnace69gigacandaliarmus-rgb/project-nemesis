package com.projectnemesis.hunt;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.sense.Surveyor;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.squad.Squads;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2DoubleOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Set;

/**
 * What the blocks mean for somebody who wants to get through: free, in the way, a floor, water, dangerous. It only looks
 * at loaded land and never loads any. Answers are kept for one search.
 */
final class Terrain {
    static final int UNLOADED = 1;
    /** Something is in the way. */
    static final int SOLID = 1 << 1;
    /** Its top is a full block high, so one can stand on it. */
    static final int FLOOR = 1 << 2;
    static final int WATER = 1 << 3;
    static final int HARMFUL = 1 << 4;
    static final int CLIMB = 1 << 5;
    /** Opens by hand. */
    static final int DOOR = 1 << 6;
    /** A slab or carpet: he walks over it without jumping. */
    static final int LOW = 1 << 7;
    /** Cannot or must not be broken. */
    static final int FIXED = 1 << 8;
    /** Falls down when the block below is gone. */
    static final int LOOSE = 1 << 9;
    /** So much higher than the ground that he needs more room above his head there. */
    static final int RAISED = 1 << 10;

    static final double IMPOSSIBLE = 1.0E6;
    /** Water that is not deeper than this carries nobody. */
    private static final float SHALLOW = 0.4F;
    /** Digging with the head under water takes five times as long. */
    private static final double WET_DIGGING = 5.0;

    private final Level level;
    private final NemesisPlayer player;
    /** Whether he may break something. */
    private final boolean digs;
    /** Nobody digs through a treasure. */
    private final Set<BlockPos> treasures;
    private final Long2IntOpenHashMap known = new Long2IntOpenHashMap(4096);
    private final Reference2DoubleOpenHashMap<BlockState> digging = new Reference2DoubleOpenHashMap<>();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private LevelChunk chunk;
    private int chunkX = Integer.MAX_VALUE;
    private int chunkZ = Integer.MAX_VALUE;

    /** @param careful break nothing on the way */
    Terrain(NemesisPlayer player, boolean careful) {
        this.player = player;
        this.digs = !careful && NemesisConfig.DIGGING.get();
        this.level = player.level();
        this.treasures = Squads.get(player.server).treasures().places(player.serverLevel());
        this.known.defaultReturnValue(-1);
        this.digging.defaultReturnValue(-2.0);
    }

    /** Nobody goes through this block, whatever it looks like. */
    void forbid(BlockPos pos) {
        this.known.put(pos.asLong(), HARMFUL | FIXED);
    }

    private BlockState state(int x, int y, int z) {
        int cx = x >> 4;
        int cz = z >> 4;
        if (cx != this.chunkX || cz != this.chunkZ) {
            this.chunkX = cx;
            this.chunkZ = cz;
            this.chunk = this.level.getChunkSource().getChunkNow(cx, cz);
        }
        return this.chunk == null ? null : this.chunk.getBlockState(this.cursor.set(x, y, z));
    }

    int at(int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        int flags = this.known.get(key);
        if (flags < 0) {
            flags = this.judge(x, y, z);
            this.known.put(key, flags);
        }
        return flags;
    }

    private int judge(int x, int y, int z) {
        BlockState state = this.state(x, y, z);
        if (state == null || y < this.level.getMinBuildHeight()) {
            return state == null ? UNLOADED | SOLID | FIXED : HARMFUL | FIXED;
        }
        if (state.isAir()) {
            return 0;
        }
        if (state.is(Blocks.POWDER_SNOW)) {
            // Nobody can stand on it or climb out of it, so he shovels it away
            return this.digs ? SOLID : SOLID | FIXED;
        }
        int flags = 0;
        FluidState fluid = state.getFluidState();
        if (fluid.is(FluidTags.WATER) && fluid.getOwnHeight() > SHALLOW) {
            flags |= WATER;
        }
        if (Surveyor.hurts(state)) {
            flags |= HARMFUL;
        }
        if (state.is(BlockTags.CLIMBABLE)) {
            flags |= CLIMB;
        }
        this.cursor.set(x, y, z);
        VoxelShape shape = state.getCollisionShape(this.level, this.cursor);
        if (!shape.isEmpty() && (flags & CLIMB) == 0) {
            double top = shape.max(Direction.Axis.Y);
            if (state.is(BlockTags.WOODEN_DOORS) || state.getBlock() instanceof FenceGateBlock) {
                flags |= DOOR;
            } else if (top <= 0.6) {
                flags |= top > 0.2 ? LOW | RAISED : LOW;
            } else {
                flags |= SOLID;
                if (top <= 1.0) {
                    flags |= FLOOR;
                }
            }
        }
        float hardness = state.getDestroySpeed(this.level, this.cursor);
        if (hardness < 0.0F || state.hasBlockEntity() || !this.digs
                || state.getBlock() instanceof DoorBlock && !state.is(BlockTags.WOODEN_DOORS) || this.treasures.contains(this.cursor)) {
            flags |= FIXED;
        }
        if (state.getBlock() instanceof FallingBlock) {
            flags |= LOOSE;
        }
        return flags;
    }

    boolean free(int x, int y, int z) {
        return (this.at(x, y, z) & (SOLID | HARMFUL | UNLOADED)) == 0;
    }

    /** How many blocks he needs to have a floor here: one if there is something solid next to it, two around a corner, 0 if nothing is near. */
    int anchor(int x, int y, int z) {
        boolean near = false;
        for (Direction side : Direction.values()) {
            int nx = x + side.getStepX();
            int ny = y + side.getStepY();
            int nz = z + side.getStepZ();
            int neighbor = this.at(nx, ny, nz);
            if ((neighbor & (SOLID | UNLOADED)) == SOLID) {
                return 1;
            }
            for (Direction further : Direction.values()) {
                near |= further != side.getOpposite()
                        && (this.at(nx + further.getStepX(), ny + further.getStepY(), nz + further.getStepZ()) & (SOLID | UNLOADED)) == SOLID;
            }
        }
        return near ? 2 : 0;
    }

    /** Whether he can stand with his feet in this block. */
    boolean stands(int x, int y, int z) {
        int feet = this.at(x, y, z);
        return (feet & (WATER | CLIMB | LOW)) != 0 || (this.at(x, y - 1, z) & FLOOR) != 0 && (this.at(x, y - 1, z) & HARMFUL) == 0;
    }

    /**
     * Ticks to get this block out of the way: 0 if it is free, a little for a door, {@link #IMPOSSIBLE} if it has to stay.
     */
    double clear(int x, int y, int z) {
        int flags = this.at(x, y, z);
        if ((flags & (HARMFUL | UNLOADED)) != 0) {
            return IMPOSSIBLE;
        }
        if ((flags & DOOR) != 0) {
            return 4.0;
        }
        if ((flags & SOLID) == 0) {
            return 0.0;
        }
        if ((flags & FIXED) != 0) {
            return IMPOSSIBLE;
        }
        double wet = 0.0;
        for (Direction side : Direction.values()) {
            if (side == Direction.DOWN) {
                continue;
            }
            int neighbor = this.at(x + side.getStepX(), y + side.getStepY(), z + side.getStepZ());
            if ((neighbor & HARMFUL) != 0 && this.isLava(x + side.getStepX(), y + side.getStepY(), z + side.getStepZ())) {
                return IMPOSSIBLE;
            }
            if ((neighbor & WATER) != 0) {
                if (side == Direction.UP) {
                    // It would pour down on him and fill the whole tunnel
                    return IMPOSSIBLE;
                }
                wet = 80.0;
            }
            if (side == Direction.UP && (neighbor & LOOSE) != 0) {
                wet += 20.0;
            }
        }
        return this.digTicks(x, y, z) + 3.0 + wet;
    }

    /** The same for somebody who stands under water. For him it does not matter that the water comes in. */
    double clearDiving(int x, int y, int z) {
        int flags = this.at(x, y, z);
        if ((flags & (SOLID | DOOR | HARMFUL | UNLOADED)) != SOLID) {
            return this.clear(x, y, z);
        }
        if ((flags & FIXED) != 0) {
            return IMPOSSIBLE;
        }
        for (Direction side : Direction.values()) {
            if (this.isLava(x + side.getStepX(), y + side.getStepY(), z + side.getStepZ())) {
                return IMPOSSIBLE;
            }
        }
        return this.digTicks(x, y, z) * WET_DIGGING + 3.0;
    }

    private boolean isLava(int x, int y, int z) {
        BlockState state = this.state(x, y, z);
        return state != null && state.getFluidState().is(FluidTags.LAVA);
    }

    private double digTicks(int x, int y, int z) {
        BlockState state = this.state(x, y, z);
        if (state == null) {
            // A search takes several ticks, and in the meantime this land was unloaded
            return IMPOSSIBLE;
        }
        double ticks = this.digging.getDouble(state);
        if (ticks < -1.5) {
            ticks = this.player.hands().backpack().digTicks(state, state.getDestroySpeed(this.level, this.cursor.set(x, y, z)));
            this.digging.put(state, ticks);
        }
        return ticks < 0.0 ? IMPOSSIBLE : ticks;
    }
}

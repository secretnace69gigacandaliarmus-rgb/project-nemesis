package com.projectnemesis.hunt;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.sense.Surveyor;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.squad.Squads;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.Reference2DoubleOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractBannerBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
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
    /** Nobody can jump from it. */
    static final int STICKY = 1 << 11;
    /** Something small that takes the place of a whole block: a slab, a carpet, a flower, a torch. Nobody can build there before it is gone. */
    static final int CLUTTER = 1 << 12;
    /** A trapdoor of wood. It opens by hand, and then there is room for somebody who goes straight up or down. */
    static final int HATCH = 1 << 13;
    static final int OPEN = 1 << 14;
    /** A trapdoor right above a ladder that looks the same way. Once it is open, the ladder goes on through it. */
    static final int RUNG = 1 << 15;
    /** One can stand on it, but it is as thin as a glass pane, so nobody builds a tower on it. */
    static final int NARROW = 1 << 23;
    /** From here on the height of its upper side is kept, in sixteenths of a block. */
    private static final int TOP_SHIFT = 16;
    private static final int TOP_MASK = 31;
    /** And for an open trapdoor the side at which it stands upright. */
    private static final int PANEL_SHIFT = 21;
    /** Running water. It pushes everybody away who stands in it, in one of eight directions. */
    static final int RUNS = 1 << 24;
    private static final int CURRENT_SHIFT = 25;
    /** How fast somebody wades through still water, and how fast running water carries him away, in blocks per tick. */
    private static final double WADING = 0.098;
    private static final double CURRENT = 0.07;

    /** As high as a player can jump, with a little reserve. */
    static final double JUMP = 1.22;
    /** As high as he walks up without jumping. */
    static final double STEP = 0.6;

    static final double IMPOSSIBLE = 1.0E6;
    /** Water that is not deeper than this carries nobody. */
    private static final float SHALLOW = 0.4F;
    /** Digging with the head under water takes five times as long. */
    private static final double WET_DIGGING = 5.0;

    private final Level level;
    @Nullable
    private final NemesisPlayer player;
    /** Whether he may break something. */
    private final boolean digs;
    /** Nobody digs through a treasure. */
    private final Set<BlockPos> treasures;
    private final Long2IntOpenHashMap known = new Long2IntOpenHashMap(4096);
    /** Columns in which somebody else builds a tower at the moment. */
    private final LongSet crowded = new LongOpenHashSet();
    private final Reference2DoubleOpenHashMap<BlockState> digging = new Reference2DoubleOpenHashMap<>();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private LevelChunk chunk;
    private int chunkX = Integer.MAX_VALUE;
    private int chunkZ = Integer.MAX_VALUE;

    /** @param careful break nothing on the way */
    Terrain(NemesisPlayer player, boolean careful) {
        this(player.serverLevel(), player, careful);
    }

    /** For somebody who only walks, no matter who it is. */
    Terrain(ServerLevel level) {
        this(level, null, true);
    }

    private Terrain(ServerLevel level, @Nullable NemesisPlayer player, boolean careful) {
        this.player = player;
        this.digs = !careful && NemesisConfig.DIGGING.get();
        this.level = level;
        this.treasures = Squads.get(level.getServer()).treasures().places(level);
        this.known.defaultReturnValue(-1);
        this.digging.defaultReturnValue(-2.0);
    }

    /** Half hearts he gives away for a short way down. Whoever is weak stays up there. */
    int mayLose() {
        return this.player == null ? 0 : Mth.clamp((int) (this.player.getHealth() / 3.0F) - 1, 0, 5);
    }

    /** Somebody else builds a tower here. Two of them at the same place only get in each other's way. */
    void crowd(BlockPos pos) {
        this.crowded.add(ChunkPos.asLong(pos.getX(), pos.getZ()));
    }

    boolean isCrowded(int x, int z) {
        return !this.crowded.isEmpty() && this.crowded.contains(ChunkPos.asLong(x, z));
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
        if (state.is(Blocks.POWDER_SNOW) || state.is(Blocks.COBWEB)) {
            // Nobody gets out of it again, so he clears it away or goes around it
            return this.digs ? SOLID : SOLID | FIXED;
        }
        int flags = 0;
        FluidState fluid = state.getFluidState();
        if (fluid.is(FluidTags.WATER)) {
            flags |= (fluid.getOwnHeight() > SHALLOW ? WATER : 0) | (fluid.isSource() ? 0 : this.current(fluid, x, y, z));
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
            flags |= (int) Math.round(Math.min(1.5, top) * 16.0) << TOP_SHIFT;
            if (state.getBlock().getJumpFactor() < 1.0F) {
                flags |= STICKY;
            }
            if (state.is(BlockTags.WOODEN_DOORS) || state.getBlock() instanceof FenceGateBlock) {
                flags |= DOOR;
            } else if (top <= 0.6) {
                flags |= top > 0.2 ? LOW | RAISED : LOW;
            } else {
                flags |= SOLID;
                boolean upright = state.getBlock() instanceof TrapDoorBlock && state.getValue(TrapDoorBlock.OPEN);
                if (top <= 1.0 && !upright) {
                    flags |= topArea(shape, top) < 0.3 ? FLOOR | NARROW : FLOOR;
                }
            }
        }
        if ((flags & (SOLID | DOOR)) == 0 && ((flags & LOW) != 0 || !state.canBeReplaced())) {
            flags |= CLUTTER;
        }
        float hardness = state.getDestroySpeed(this.level, this.cursor);
        if (hardness < 0.0F || keepsSomething(state) || !this.digs
                || state.getBlock() instanceof DoorBlock && !state.is(BlockTags.WOODEN_DOORS) || this.treasures.contains(this.cursor)) {
            flags |= FIXED;
        }
        if (state.getBlock() instanceof FallingBlock) {
            flags |= LOOSE;
        }
        if (isHatch(state)) {
            flags |= HATCH | (state.getValue(TrapDoorBlock.OPEN) ? OPEN | panel(state).get2DDataValue() << PANEL_SHIFT : 0);
            if (this.player != null && state.setValue(TrapDoorBlock.OPEN, true).isLadder(this.level, this.cursor.set(x, y, z), this.player)) {
                flags |= RUNG;
            }
        }
        return flags;
    }

    /** In which direction running water flows. */
    private int current(FluidState fluid, int x, int y, int z) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (this.level.getChunkSource().getChunkNow(x + side.getStepX() >> 4, z + side.getStepZ() >> 4) == null) {
                return 0;
            }
        }
        Vec3 flow = fluid.getFlow(this.level, this.cursor.set(x, y, z));
        return flow.horizontalDistanceSqr() < 0.01 ? 0 : RUNS | ((int) Math.round(Mth.atan2(flow.z, flow.x) / Math.PI * 4.0) & 7) << CURRENT_SHIFT;
    }

    /** How many times as long as in still water it takes to wade through this place in this direction. */
    double against(int x, int y, int z, int dx, int dz) {
        int flags = this.at(x, y, z);
        if ((flags & RUNS) == 0) {
            return 1.0;
        }
        double angle = (flags >> CURRENT_SHIFT & 7) * Math.PI / 4.0;
        return WADING / (WADING + CURRENT * (Math.cos(angle) * dx + Math.sin(angle) * dz) / Math.hypot(dx, dz));
    }

    /** How much room there is on the highest part of it, 1 for a whole block. */
    private static double topArea(VoxelShape shape, double top) {
        double[] area = {0.0};
        shape.forAllBoxes((x0, y0, z0, x1, y1, z1) -> area[0] += y1 > top - 0.01 ? (x1 - x0) * (z1 - z0) : 0.0);
        return area[0];
    }

    /** A chest, a furnace or something similar of another mod. Nobody loses his things only because one of them was in a hurry. */
    private static boolean keepsSomething(BlockState state) {
        return state.hasBlockEntity() && !(state.getBlock() instanceof BedBlock || state.getBlock() instanceof DaylightDetectorBlock || state.getBlock() instanceof ComparatorBlock
                || state.getBlock() instanceof AbstractBannerBlock);
    }

    boolean free(int x, int y, int z) {
        return (this.at(x, y, z) & (SOLID | HARMFUL | UNLOADED)) == 0;
    }

    static boolean isHatch(BlockState state) {
        return state.getBlock() instanceof TrapDoorBlock && state.is(BlockTags.WOODEN_TRAPDOORS);
    }

    /** The side at which an open trapdoor stands upright, so nobody gets in or out there. */
    static Direction panel(BlockState state) {
        return state.getValue(TrapDoorBlock.FACING).getOpposite();
    }

    /** An open trapdoor through which somebody can walk who goes from one column to the next in this direction. */
    private boolean openTo(int x, int y, int z, int dx, int dz) {
        int flags = this.at(x, y, z);
        Direction panel = Direction.from2DDataValue(flags >> PANEL_SHIFT & 3);
        return (flags & (HATCH | OPEN)) == (HATCH | OPEN) && !(panel.getStepX() == dx && panel.getStepZ() == dz);
    }

    /** Whether the trapdoor he stands in is in his way, if there is one. */
    boolean leaves(int x, int y, int z, int dx, int dz) {
        return (this.at(x, y, z) & (HATCH | OPEN)) != (HATCH | OPEN) || this.openTo(x, y, z, dx, dz);
    }

    /** The same as {@link #clear} for somebody who comes from the side. */
    double enter(int x, int y, int z, int dx, int dz) {
        return this.openTo(x, y, z, -dx, -dz) ? 0.0 : this.clear(x, y, z);
    }

    /** The same for somebody who goes straight up or down. A trapdoor only has to be opened. */
    double through(int x, int y, int z) {
        int flags = this.at(x, y, z);
        return (flags & HATCH) == 0 ? this.clear(x, y, z) + this.lift(x, y, z) : (flags & OPEN) == 0 ? 6.0 : 0.0;
    }

    /** How high the upper side of this block is, 0 if there is nothing in it. */
    double top(int x, int y, int z) {
        return (this.at(x, y, z) >> TOP_SHIFT & TOP_MASK) / 16.0;
    }

    /**
     * Where the feet of somebody are who stands in this block, seen from its lower side: half a block higher on a slab, a
     * little lower on soul sand or a path.
     */
    double feet(int x, int y, int z) {
        int here = this.at(x, y, z);
        if ((here & LOW) != 0) {
            return this.top(x, y, z);
        }
        return (here & (WATER | CLIMB)) == 0 && (this.at(x, y - 1, z) & FLOOR) != 0 ? this.top(x, y - 1, z) - 1.0 : 0.0;
    }

    /** Whether somebody who stands at the first place can get up to the second one with a jump. A block with a slab on it is too high, except from another slab. */
    boolean jumpsTo(int x, int y, int z, int tx, int ty, int tz) {
        int under = this.at(x, y, z) & LOW;
        boolean stuck = ((under != 0 ? this.at(x, y, z) : this.at(x, y - 1, z)) & STICKY) != 0;
        return ty + this.feet(tx, ty, tz) - y - this.feet(x, y, z) <= (stuck ? STEP : JUMP);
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

    /**
     * Ticks to take away the slab, the carpet or the flower in this block, so that there is room for a whole block or a way
     * down. 0 if there is nothing of this kind, {@link #IMPOSSIBLE} if it has to stay.
     */
    double sweep(int x, int y, int z) {
        int flags = this.at(x, y, z);
        if ((flags & CLUTTER) == 0) {
            return 0.0;
        }
        return (flags & (FIXED | HARMFUL | UNLOADED)) != 0 ? IMPOSSIBLE : this.digTicks(x, y, z) + 3.0;
    }

    /** The same, but only if it is something he stands on. */
    double lift(int x, int y, int z) {
        return (this.at(x, y, z) & LOW) == 0 ? 0.0 : this.sweep(x, y, z);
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
        if (state == null || this.player == null) {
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

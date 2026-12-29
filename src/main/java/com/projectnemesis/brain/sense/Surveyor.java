package com.projectnemesis.brain.sense;

import com.projectnemesis.brain.fight.Surroundings;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Looks at the ground around him: walls, cliffs, water, and projectiles on their way. Only land that is already loaded counts. */
public final class Surveyor {
    private static final double DIAGONAL = Math.sqrt(0.5);
    private static final int DEEP = 4;

    private final Level level;
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private LevelChunk chunk;
    private int chunkX = Integer.MAX_VALUE;
    private int chunkZ = Integer.MAX_VALUE;

    public Surveyor(Level level) {
        this.level = level;
    }

    private BlockState block(int x, int y, int z) {
        int cx = x >> 4;
        int cz = z >> 4;
        if (cx != this.chunkX || cz != this.chunkZ) {
            this.chunkX = cx;
            this.chunkZ = cz;
            this.chunk = this.level.getChunkSource().getChunkNow(cx, cz);
        }
        return this.chunk == null ? Blocks.BEDROCK.defaultBlockState() : this.chunk.getBlockState(this.cursor.set(x, y, z));
    }

    /** Height of what stands in the way inside this block, 0 if it is free. */
    private double solid(int x, int y, int z) {
        BlockState state = this.block(x, y, z);
        if (state.isAir()) {
            return 0.0;
        }
        var shape = state.getCollisionShape(this.level, this.cursor.set(x, y, z));
        return shape.isEmpty() ? 0.0 : shape.max(net.minecraft.core.Direction.Axis.Y);
    }

    public static boolean hurts(BlockState state) {
        return state.getFluidState().is(FluidTags.LAVA) || state.is(BlockTags.FIRE) || state.is(Blocks.CACTUS) || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.WITHER_ROSE) || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.POWDER_SNOW)
                || state.is(BlockTags.CAMPFIRES) && state.hasProperty(CampfireBlock.LIT) && state.getValue(CampfireBlock.LIT);
    }

    /** Fills in the eight directions around a fighter. {@code fx, fz} points at the opponent. */
    public void look(LivingEntity me, double fx, double fz, Surroundings out) {
        double lx = fz;
        double lz = -fx;
        float[] result = new float[3];
        for (int octant = 0; octant < 8; octant++) {
            double f = octant == 0 ? 1 : octant == 1 || octant == 7 ? DIAGONAL : octant == 2 || octant == 6 ? 0 : octant == 4 ? -1 : -DIAGONAL;
            double l = octant == 0 || octant == 4 ? 0 : octant == 2 ? 1 : octant == 6 ? -1 : octant < 4 ? DIAGONAL : -DIAGONAL;
            this.walk(me.getX(), me.getY(), me.getZ(), me.isInWater(), fx * f + lx * l, fz * f + lz * l, result);
            out.clear[octant] = result[0];
            out.drop[octant] = result[1];
            out.shore[octant] = result[2];
        }
    }

    public void lookBehind(double x, double y, double z, double fx, double fz, Surroundings out) {
        float[] result = new float[3];
        this.walk(x, y, z, false, fx, fz, result);
        out.foeWall = result[0];
        out.foeDrop = result[1];
    }

    /** Walks along a line in his mind until something stops him. */
    private void walk(double x, double y, double z, boolean swims, double dx, double dz, float[] out) {
        out[0] = out[1] = out[2] = Surroundings.VIEW;
        int level = Mth.floor(y + 0.2);
        int lastX = Integer.MAX_VALUE;
        int lastZ = Integer.MAX_VALUE;
        for (double s = 0.5; s <= Surroundings.VIEW; s += 0.5) {
            int bx = Mth.floor(x + dx * s);
            int bz = Mth.floor(z + dz * s);
            if (bx == lastX && bz == lastZ) {
                continue;
            }
            lastX = bx;
            lastZ = bz;
            float at = (float) (s - 0.25);
            if (this.solid(bx, level, bz) > 0.6 || this.solid(bx, level + 1, bz) > 0.0) {
                // One block up is possible with a jump
                if (this.solid(bx, level, bz) <= 1.01 && this.solid(bx, level + 1, bz) <= 0.6 && this.solid(bx, level + 2, bz) == 0.0
                        && this.solid(bx, level, bz) > 0.0) {
                    level++;
                } else {
                    out[0] = at;
                    return;
                }
            }
            if (hurts(this.block(bx, level, bz))) {
                out[1] = at;
                return;
            }
            boolean wet = this.block(bx, level, bz).getFluidState().is(FluidTags.WATER);
            int fall = 0;
            while (!wet && fall < DEEP && this.solid(bx, level - 1, bz) == 0.0 && this.solid(bx, level, bz) == 0.0) {
                BlockState below = this.block(bx, level - 1, bz);
                if (hurts(below)) {
                    out[1] = at;
                    return;
                }
                wet = below.getFluidState().is(FluidTags.WATER);
                level--;
                fall++;
            }
            if (fall >= DEEP && !wet || hurts(this.block(bx, level - 1, bz))) {
                out[1] = at;
                return;
            }
            if (wet != swims && out[2] == Surroundings.VIEW) {
                out[2] = at;
            }
        }
    }

    /**
     * Whether he can simply run up to somebody until he is in reach: no wall, no hole and nothing harmful in between.
     * Otherwise he needs a way around it, or has to dig or build.
     */
    public boolean leadsTo(LivingEntity me, LivingEntity other) {
        double dx = other.getX() - me.getX();
        double dz = other.getZ() - me.getZ();
        double distance = Math.sqrt(dx * dx + dz * dz);
        double end = distance - (me.getBbWidth() + other.getBbWidth()) * 0.5 - 0.6;
        int level = Mth.floor(me.getY() + 0.2);
        int lastX = Integer.MAX_VALUE;
        int lastZ = Integer.MAX_VALUE;
        for (double s = 0.5; s <= end; s += 0.5) {
            int bx = Mth.floor(me.getX() + dx / distance * s);
            int bz = Mth.floor(me.getZ() + dz / distance * s);
            if (bx == lastX && bz == lastZ) {
                continue;
            }
            lastX = bx;
            lastZ = bz;
            double feet = this.solid(bx, level, bz);
            if (feet > 0.6 || this.solid(bx, level + 1, bz) > 0.0) {
                if (feet <= 0.0 || feet > 1.01 || this.solid(bx, level + 1, bz) > 0.6 || this.solid(bx, level + 2, bz) > 0.0) {
                    return false;
                }
                level++;
            }
            int fall = 0;
            while (this.solid(bx, level - 1, bz) == 0.0 && this.solid(bx, level, bz) == 0.0 && !hurts(this.block(bx, level, bz))
                    && !this.block(bx, level, bz).getFluidState().is(FluidTags.WATER)) {
                level--;
                if (++fall > 3) {
                    return false;
                }
            }
            if (hurts(this.block(bx, level, bz)) || hurts(this.block(bx, level - 1, bz))) {
                return false;
            }
        }
        double up = other.getY() - level;
        return up < 2.3 && up > -3.5;
    }

    /** Whether he sees somebody: a free line from eye to eye or to the chest. */
    public static boolean sees(LivingEntity me, LivingEntity other) {
        return free(me, me.getEyePosition(), other.getEyePosition()) || free(me, me.getEyePosition(), other.position().add(0.0, other.getBbHeight() * 0.5, 0.0));
    }

    public static boolean free(Entity viewer, Vec3 from, Vec3 to) {
        return viewer.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, viewer)).getType() == HitResult.Type.MISS;
    }

    /** The projectile that will reach him first. His own do not count, and neither do arrows that are stuck in the ground. */
    public static void projectiles(LivingEntity me, Surroundings out) {
        out.projectile = false;
        double soonest = 30.0;
        for (Projectile shot : me.level().getEntitiesOfClass(Projectile.class, me.getBoundingBox().inflate(16.0, 8.0, 16.0))) {
            if (shot.getOwner() == me || shot instanceof AbstractArrow && shot.tickCount > 1 && shot.getX() == shot.xo && shot.getZ() == shot.zo) {
                continue;
            }
            Vec3 speed = shot.getDeltaMovement();
            double flat = Math.sqrt(speed.x * speed.x + speed.z * speed.z);
            if (flat < 0.05) {
                continue;
            }
            double px = me.getX() - shot.getX();
            double pz = me.getZ() - shot.getZ();
            double closing = (px * speed.x + pz * speed.z) / flat;
            double miss = Math.abs(px * speed.z - pz * speed.x) / flat;
            double eta = closing / flat;
            if (closing > 0.0 && miss < 4.0 && eta < soonest) {
                soonest = eta;
                out.projectile = true;
                out.shotX = shot.getX();
                out.shotY = shot.getY();
                out.shotZ = shot.getZ();
                out.shotVx = speed.x;
                out.shotVy = speed.y;
                out.shotVz = speed.z;
            }
        }
    }

    public static boolean isRealPlayer(Entity entity) {
        return entity instanceof Player && !(entity instanceof com.projectnemesis.body.NemesisPlayer);
    }
}

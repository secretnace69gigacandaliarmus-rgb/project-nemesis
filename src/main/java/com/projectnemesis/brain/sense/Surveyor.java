package com.projectnemesis.brain.sense;

import com.projectnemesis.brain.fight.Fight;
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
        Line line = new Line(Mth.floor(me.getY() + 0.2));
        if (this.follow(line, me.position(), dx / distance, dz / distance, end) < end) {
            return false;
        }
        double up = other.getY() - line.height;
        return up < 2.3 && up > -3.5;
    }

    /** How far somebody can run straight towards a place before something is in his way. */
    public double runsFree(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        double distance = Math.sqrt(dx * dx + dz * dz);
        return distance < 0.5 ? distance : this.follow(new Line(Mth.floor(from.y + 0.2)), from, dx / distance, dz / distance, distance);
    }

    /** Height of the feet while walking along a straight line. */
    private static final class Line {
        private int height;

        private Line(int height) {
            this.height = height;
        }
    }

    /** Walks along a line in his mind, up and down single steps. Returns how far he gets. */
    private double follow(Line line, Vec3 from, double x, double z, double end) {
        int lastX = Integer.MAX_VALUE;
        int lastZ = Integer.MAX_VALUE;
        for (double s = 0.5; s <= end; s += 0.5) {
            int bx = Mth.floor(from.x + x * s);
            int bz = Mth.floor(from.z + z * s);
            if (bx == lastX && bz == lastZ) {
                continue;
            }
            lastX = bx;
            lastZ = bz;
            double feet = this.solid(bx, line.height, bz);
            if (feet > 0.6 || this.solid(bx, line.height + 1, bz) > 0.0) {
                if (feet <= 0.0 || feet > 1.01 || this.solid(bx, line.height + 1, bz) > 0.6 || this.solid(bx, line.height + 2, bz) > 0.0) {
                    return s - 0.5;
                }
                line.height++;
            }
            int fall = 0;
            while (this.solid(bx, line.height - 1, bz) == 0.0 && this.solid(bx, line.height, bz) == 0.0 && !hurts(this.block(bx, line.height, bz))
                    && !this.block(bx, line.height, bz).getFluidState().is(FluidTags.WATER)) {
                line.height--;
                if (++fall > 3) {
                    return s - 0.5;
                }
            }
            if (hurts(this.block(bx, line.height, bz)) || hurts(this.block(bx, line.height - 1, bz))) {
                return s - 0.5;
            }
        }
        return Math.max(0.0, end);
    }

    /** Whether he sees somebody: a free line from eye to eye or to the chest. */
    public static boolean sees(LivingEntity me, LivingEntity other) {
        return free(me, me.getEyePosition(), other.getEyePosition()) || free(me, me.getEyePosition(), other.position().add(0.0, other.getBbHeight() * 0.5, 0.0));
    }

    public static boolean free(Entity viewer, Vec3 from, Vec3 to) {
        return viewer.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, viewer)).getType() == HitResult.Type.MISS;
    }

    private static final double[] HIDE_AT = {1.2, 2.4, 3.6, 4.8};

    /**
     * Looks for the next place where the opponent cannot see him, and for one from which he sees the opponent. Needs
     * {@link #look} first. {@code fx, fz} points at the opponent.
     */
    public void cover(LivingEntity me, LivingEntity foe, double fx, double fz, Surroundings out) {
        out.cover = out.peek = Surroundings.VIEW;
        out.coverOctant = out.peekOctant = -1;
        Vec3 eye = foe.getEyePosition();
        Vec3 chest = foe.position().add(0.0, foe.getBbHeight() * 0.65, 0.0);
        if (this.hidden(me, eye, me.getX(), me.getY(), me.getZ())) {
            out.cover = 0.0F;
        }
        if (out.sight) {
            out.peek = 0.0F;
        }
        for (int octant = 0; octant < 8; octant++) {
            double free = Math.min(out.clear[octant], out.drop[octant]) - 0.4;
            double f = Math.cos(octant * Math.PI / 4.0);
            double l = Math.sin(octant * Math.PI / 4.0);
            double dx = fx * f + fz * l;
            double dz = fz * f - fx * l;
            for (double away : HIDE_AT) {
                if (away > free || away >= out.cover && away >= out.peek) {
                    break;
                }
                double px = me.getX() + dx * away;
                double pz = me.getZ() + dz * away;
                double feet = this.feet(px, me.getY(), pz);
                if (away < out.cover && this.hidden(me, eye, px, feet, pz)) {
                    out.cover = (float) away;
                    out.coverOctant = octant;
                }
                if (away < out.peek && free(me, new Vec3(px, feet + 1.62, pz), chest)) {
                    out.peek = (float) away;
                    out.peekOctant = octant;
                }
            }
        }
    }

    private boolean hidden(Entity me, Vec3 eye, double x, double y, double z) {
        return !free(me, eye, new Vec3(x, y + 1.6, z)) && !free(me, eye, new Vec3(x, y + 0.7, z));
    }

    /** Where he would stand at this place, one block up or a few down. */
    private double feet(double x, double y, double z) {
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        int level = Mth.floor(y + 0.2);
        if (this.solid(bx, level, bz) > 0.0) {
            return level + 1;
        }
        for (int i = 0; i < 3 && this.solid(bx, level - 1, bz) == 0.0; i++) {
            level--;
        }
        return level;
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
            if (flat < 0.05 || flat > Fight.VISIBLE_SPEED) {
                // Nobody sees a bullet coming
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

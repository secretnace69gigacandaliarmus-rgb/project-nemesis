package com.projectnemesis.hunt;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Places to stand that can be reached on foot from somewhere. Whoever has to wait, guard, wander around or come back inside of a
 * house gets a place in this house, and not one on its roof or in its walls.
 */
public final class Spots {
    private static final int DEEPEST = 3;
    /** Never looks at more places than this. */
    private static final int MOST = 900;

    private Spots() {
    }

    /**
     * Everything that can be reached from here without breaking anything, the closest first. Doors are open for him, but nobody
     * waits in a door.
     *
     * @param from a place to stand, or a block: then it begins next to the block
     */
    public static List<BlockPos> around(ServerLevel level, BlockPos from, double radius) {
        Terrain terrain = new Terrain(level);
        ArrayDeque<BlockPos> open = new ArrayDeque<>();
        Set<BlockPos> seen = new HashSet<>();
        for (BlockPos start : starts(terrain, from)) {
            open.add(start);
            seen.add(start);
        }
        List<BlockPos> found = new ArrayList<>();
        while (!open.isEmpty() && seen.size() < MOST) {
            BlockPos at = open.poll();
            if (suits(terrain, at)) {
                found.add(at);
            }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos next = step(terrain, at, side);
                if (next != null && flat(next, from) <= radius && Math.abs(next.getY() - from.getY()) <= radius && seen.add(next)) {
                    open.add(next);
                }
            }
        }
        found.sort(Comparator.comparingDouble(spot -> spot.distSqr(from)));
        return found;
    }

    /** The exact place of somebody who stands there. On a slab it is half a block higher than on the ground. */
    public static Vec3 footing(Level level, BlockPos pos) {
        VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
        double up = shape.isEmpty() ? 0.0 : shape.max(Direction.Axis.Y);
        return Vec3.atBottomCenterOf(pos).add(0.0, up <= Terrain.STEP ? up : 0.0, 0.0);
    }

    private static double flat(BlockPos a, BlockPos b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    private static boolean suits(Terrain terrain, BlockPos at) {
        int here = terrain.at(at.getX(), at.getY(), at.getZ());
        return (here & (Terrain.DOOR | Terrain.WATER | Terrain.CLIMB | Terrain.HARMFUL)) == 0;
    }

    private static boolean standable(Terrain t, int x, int y, int z) {
        return t.free(x, y, z) && t.free(x, y + 1, z) && t.stands(x, y, z) && (t.feet(x, y, z) < 0.2 || t.free(x, y + 2, z));
    }

    /** The place itself, or the next ones to it. */
    private static List<BlockPos> starts(Terrain terrain, BlockPos from) {
        if (standable(terrain, from.getX(), from.getY(), from.getZ())) {
            return List.of(from.immutable());
        }
        for (int away = 1; away <= 3; away++) {
            List<BlockPos> next = new ArrayList<>();
            for (BlockPos pos : BlockPos.betweenClosed(from.offset(-away, -away, -away), from.offset(away, away, away))) {
                if (standable(terrain, pos.getX(), pos.getY(), pos.getZ())) {
                    next.add(pos.immutable());
                }
            }
            if (!next.isEmpty()) {
                // Only the closest one, otherwise it could begin on both sides of a wall or of a roof
                BlockPos best = next.stream().min(Comparator.comparingDouble(pos -> pos.distSqr(from) + (pos.getY() > from.getY() ? 0.5 : 0.0))).get();
                return List.of(best);
            }
        }
        return List.of();
    }

    @Nullable
    private static BlockPos step(Terrain t, BlockPos at, Direction side) {
        int x = at.getX() + side.getStepX();
        int y = at.getY();
        int z = at.getZ() + side.getStepZ();
        if (t.free(x, y, z) && t.free(x, y + 1, z)) {
            for (int d = 0; d <= DEEPEST; d++) {
                if (!t.free(x, y - d, z)) {
                    return null;
                }
                if (t.stands(x, y - d, z)) {
                    return t.feet(x, y - d, z) < 0.2 || t.free(x, y - d + 2, z) ? new BlockPos(x, y - d, z) : null;
                }
            }
            return null;
        }
        boolean up = (t.at(x, y, z) & Terrain.FLOOR) != 0 && standable(t, x, y + 1, z) && t.free(at.getX(), y + 2, at.getZ())
                && t.jumpsTo(at.getX(), y, at.getZ(), x, y + 1, z);
        return up ? new BlockPos(x, y + 1, z) : null;
    }

    /** One of them at about this distance, null if there is none. */
    @Nullable
    public static BlockPos near(ServerLevel level, BlockPos center, double distance, RandomSource random) {
        List<BlockPos> all = around(level, center, distance + 1.5);
        if (all.isEmpty()) {
            return null;
        }
        List<BlockPos> fitting = all.stream().filter(spot -> flat(spot, center) >= distance * 0.5).toList();
        List<BlockPos> from = fitting.isEmpty() ? all : fitting;
        return from.get(random.nextInt(from.size()));
    }

    /**
     * Places for several guards around something: on all sides, close, but not in the way of each other.
     *
     * @return at most so many, fewer if there is no room
     */
    public static List<BlockPos> ring(ServerLevel level, BlockPos center, double inner, double outer, int count) {
        List<BlockPos> all = new ArrayList<>(around(level, center, outer).stream().filter(spot -> flat(spot, center) >= inner).toList());
        List<BlockPos> chosen = new ArrayList<>();
        for (int i = 0; i < count && !all.isEmpty(); i++) {
            double wanted = Math.PI * 2.0 * i / count + 0.4;
            BlockPos best = null;
            double bestScore = Double.MAX_VALUE;
            for (BlockPos spot : all) {
                double angle = Mth.atan2(spot.getZ() - center.getZ(), spot.getX() - center.getX());
                double off = Math.abs(Math.atan2(Math.sin(angle - wanted), Math.cos(angle - wanted)));
                double crowded = chosen.stream().anyMatch(other -> other.closerThan(spot, 2.0)) ? 2.0 : 0.0;
                double score = off + Math.abs(flat(spot, center) - (inner + outer) * 0.5) * 0.15 + Math.abs(spot.getY() - center.getY()) * 0.2 + crowded;
                if (score < bestScore) {
                    bestScore = score;
                    best = spot;
                }
            }
            chosen.add(best);
            all.remove(best);
        }
        return chosen;
    }
}

package com.projectnemesis.client.director;

import com.projectnemesis.director.Sighting;
import com.projectnemesis.networking.DirectorStatePacket;
import com.projectnemesis.squad.Route;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * What lies below the mouse pointer.
 *
 * @param nemesis  one of them, or the one whose path this is
 * @param entity   somebody else: a mob or a real player
 * @param treasure a treasure on the screen
 * @param point    a point of the path of {@code nemesis} that somebody has drawn, or -1
 * @param insert   his path was hit between two points: a new point would get this number. Otherwise -1
 * @param block    the block behind everything else
 * @param stand    where somebody would stand if he was put there
 */
record Target(@Nullable UUID nemesis, @Nullable LivingEntity entity, @Nullable UUID treasure, int point, int insert, @Nullable BlockPos block, @Nullable BlockPos stand) {
    private static final double FAR = 256.0;
    /** So close to a sign on the screen counts as on it. */
    private static final double SIGN = 7.0;
    private static final double LINE = 5.0;
    /** People are easier to hit than their real size. */
    private static final double GENEROUS = 0.25;

    boolean onPath() {
        return this.point >= 0 || this.insert >= 0;
    }

    boolean isSomebody() {
        return this.nemesis != null && !this.onPath();
    }

    /** @param paths those whose paths can be changed at the moment */
    static Target find(double x, double y, Collection<UUID> paths) {
        Minecraft minecraft = Minecraft.getInstance();
        WorldView view = DirectorClient.VIEW;
        Vec3 eye = view.eye();
        Vec3 way = view.direction(x, y);
        Vec3 end = eye.add(way.scale(FAR));
        BlockHitResult hit = minecraft.level == null || minecraft.player == null ? null
                : minecraft.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, minecraft.player));
        boolean ground = hit != null && hit.getType() != HitResult.Type.MISS;
        BlockPos block = ground ? hit.getBlockPos() : null;
        BlockPos stand = ground ? stand(minecraft.level, hit) : null;
        for (UUID id : paths) {
            int point = pointAt(view, x, y, id);
            if (point >= 0) {
                return new Target(id, null, null, point, -1, block, stand);
            }
        }
        Target sign = signAt(view, x, y, block, stand);
        if (sign != null) {
            return sign;
        }
        LivingEntity closest = minecraft.level == null ? null : entityOn(minecraft, eye, ground ? hit.getLocation() : end);
        if (closest != null) {
            boolean his = DirectorClient.sighting(closest.getUUID()) != null;
            return new Target(his ? closest.getUUID() : null, his ? null : closest, null, -1, -1, block, stand);
        }
        for (UUID id : paths) {
            int insert = lineAt(view, x, y, id);
            if (insert >= 0) {
                return new Target(id, null, null, -1, insert, block, stand);
            }
        }
        return new Target(null, null, null, -1, -1, block, stand);
    }

    /** The cell in which somebody would stand who is put there: on the block, in front of a wall, or on the ground below. */
    private static BlockPos stand(Level level, BlockHitResult hit) {
        BlockPos pos = hit.getBlockPos();
        VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
        if (shape.isEmpty() || shape.max(Direction.Axis.Y) <= 0.6) {
            return pos;
        }
        pos = pos.relative(hit.getDirection());
        for (int i = 0; i < 12 && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty() && level.getBlockState(pos.below()).getCollisionShape(level, pos.below()).isEmpty(); i++) {
            pos = pos.below();
        }
        return pos;
    }

    @Nullable
    private static LivingEntity entityOn(Minecraft minecraft, Vec3 from, Vec3 to) {
        LivingEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Entity entity : minecraft.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || living == minecraft.player || living == minecraft.getCameraEntity() || !living.isAlive() || living.isSpectator()) {
                continue;
            }
            var box = living.getBoundingBox().inflate(GENEROUS);
            Vec3 point = box.contains(from) ? from : box.clip(from, to).orElse(null);
            if (point != null && point.distanceToSqr(from) < bestDistance) {
                bestDistance = point.distanceToSqr(from);
                best = living;
            }
        }
        return best;
    }

    /** The sign above somebody who may be behind a wall, or a treasure. */
    @Nullable
    private static Target signAt(WorldView view, double x, double y, @Nullable BlockPos block, @Nullable BlockPos stand) {
        for (Overlay.Sign sign : Overlay.signs()) {
            if (x >= sign.left() && x < sign.right() && y >= sign.top() && y < sign.bottom()) {
                return new Target(sign.nemesis(), null, sign.treasure(), -1, -1, block, stand);
            }
        }
        return null;
    }

    private static int pointAt(WorldView view, double x, double y, UUID id) {
        Sighting one = DirectorClient.sighting(id);
        if (one == null || one.route() == null || !Overlay.isHere(one.route())) {
            return -1;
        }
        List<BlockPos> points = one.route().points();
        for (int i = 0; i < points.size(); i++) {
            WorldView.Spot spot = view.project(Overlay.above(points.get(i)));
            if (spot != null && Math.hypot(spot.x() - x, spot.y() - y) < SIGN) {
                return i;
            }
        }
        return -1;
    }

    /** Between which points of his path this is, as the number a new point would get. */
    private static int lineAt(WorldView view, double x, double y, UUID id) {
        Sighting one = DirectorClient.sighting(id);
        if (one == null || !one.here() || !one.alive()) {
            return -1;
        }
        Route route = one.route();
        List<Vec3> way = Overlay.way(one, DirectorClient.place(one, 1.0F));
        for (int i = 1; i < way.size(); i++) {
            if (view.distance(x, y, way.get(i - 1), way.get(i)) < LINE) {
                // Before the point he is going to right now
                return route == null ? 0 : one.step();
            }
        }
        if (route == null || !Overlay.isHere(route)) {
            return -1;
        }
        List<BlockPos> points = route.points();
        for (int i = 1; i < points.size(); i++) {
            if (view.distance(x, y, Overlay.above(points.get(i - 1)), Overlay.above(points.get(i))) < LINE) {
                return i;
            }
        }
        boolean loop = route.end() == Route.End.LOOP && points.size() > 1;
        return loop && view.distance(x, y, Overlay.above(points.get(points.size() - 1)), Overlay.above(points.get(0))) < LINE ? points.size() : -1;
    }

    /** What is marked there, null if it is no treasure. */
    @Nullable
    DirectorStatePacket.Mark mark() {
        for (DirectorStatePacket.Mark mark : DirectorClient.state().marks()) {
            boolean clicked = this.block != null && mark.id() != null && !mark.away() && BlockPos.containing(mark.place()).equals(this.block);
            if (mark.id() != null && mark.id().equals(this.treasure) || clicked) {
                return mark;
            }
        }
        return null;
    }
}

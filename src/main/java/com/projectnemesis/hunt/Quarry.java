package com.projectnemesis.hunt;

import com.projectnemesis.body.Backpack;
import com.projectnemesis.body.NemesisPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.Comparator;

/**
 * Where he gets something to build with if he has nothing left. Like every player in this situation he digs up the ground: he
 * makes a small pit at a soft place nearby and picks up what falls out of it.
 */
final class Quarry {
    /**
     * What he can build with.
     *
     * @param has   blocks he carries
     * @param more  so many he could get if he has to
     * @param ticks so long it takes to get one of them
     */
    record Stock(int has, int more, double ticks) {
        static Stock of(int has) {
            return new Stock(has, 0, 0.0);
        }

        int all() {
            return this.has + this.more;
        }

        /** Extra ticks for the next block if he has used so many of them already. */
        double price(int used) {
            return used < this.has ? 0.0 : this.ticks;
        }
    }

    /** More than this he never fetches for one way. */
    private static final int MOST = 72;
    /** A few more than he needs, because something always goes wrong. */
    private static final int RESERVE = 3;
    /** So far he goes for a better place. */
    private static final double AROUND = 8.0;
    /** A place where he gets so many without moving is good enough. */
    private static final int PLENTY = 6;
    /** From where he stands he digs this far to all sides, and so many blocks deep. */
    private static final int WIDE = 2;
    private static final int DEEP = 2;
    /** Ground that takes longer than this is too hard. */
    private static final double SOFT = 40.0;
    private static final int LONGEST = 20 * 60;
    /** So long he waits for the last things to fall down, and so long he does not ask again after he has found nothing. */
    private static final int SETTLE = 20;
    private static final int ASK_AGAIN = 20 * 20;

    private final NemesisPlayer player;
    @Nullable
    private BlockPos spot;
    private boolean there;
    private int wanted;
    private int until;
    @Nullable
    private BlockPos block;
    private int waited;
    private int emptyUntil;

    Quarry(NemesisPlayer player) {
        this.player = player;
    }

    /** What he has, and what the ground around here would give him. */
    Stock stock() {
        Backpack backpack = this.player.hands().backpack();
        int has = backpack.blockCount();
        return this.player.tickCount < this.emptyUntil ? Stock.of(has) : new Stock(has, MOST, backpack.digTicks(Blocks.DIRT.defaultBlockState(), 0.5F) + 5.0);
    }

    /**
     * Looks for a good place.
     *
     * @param blocks so many he needs all in all
     * @return false if there is nothing to dig up around here
     */
    boolean open(int blocks) {
        BlockPos here = Hunter.cell(this.player);
        this.close();
        this.spot = this.choose(here);
        for (Direction side : Direction.Plane.HORIZONTAL) {
            // Perhaps he stands on top of a pole, then he has to come down for it
            this.spot = this.spot != null ? this.spot : this.choose(Hunter.surface(this.player.level(), here.relative(side, 3)));
        }
        if (this.spot == null) {
            this.emptyUntil = this.player.tickCount + ASK_AGAIN;
            return false;
        }
        this.wanted = blocks + RESERVE;
        this.until = this.player.tickCount + LONGEST;
        return true;
    }

    /** The best place around here, null if there is none. */
    @Nullable
    private BlockPos choose(BlockPos from) {
        Terrain terrain = new Terrain(this.player, false);
        BlockPos best = null;
        int most = 0;
        for (BlockPos place : Spots.around(this.player.serverLevel(), from, AROUND)) {
            int yield = this.yield(terrain, place);
            if (yield > most) {
                most = yield;
                best = place;
            }
            if (yield >= PLENTY) {
                break;
            }
        }
        return best;
    }

    void close() {
        this.spot = null;
        this.block = null;
        this.there = false;
        this.waited = 0;
    }

    /** He does not get there, or there is nothing left, so he does without it for a while. */
    void giveUp() {
        this.close();
        this.emptyUntil = this.player.tickCount + ASK_AGAIN;
    }

    boolean isOpen() {
        return this.spot != null;
    }

    /** Whether he has reached the place and digs. */
    boolean isBusy() {
        this.there |= this.spot != null && this.player.onGround() && Hunter.cell(this.player).equals(this.spot);
        return this.there;
    }

    @Nullable
    BlockPos spot() {
        return this.spot;
    }

    /** One tick of work. Returns false when he has enough or nothing is left. */
    boolean dig() {
        int missing = this.wanted - this.player.hands().backpack().blockCount();
        if (missing <= 0) {
            this.close();
            return false;
        }
        if (this.block == null && this.player.onGround()) {
            ItemEntity lying = this.player.tickCount % 4 == 0 || this.waited > 0 ? this.lying(missing) : null;
            if (lying != null) {
                this.waited = 0;
                this.player.hands().stopDigging();
                this.player.legs().walk(this.player.legs().yawTo(lying.position()), false, false, false);
                return true;
            }
            this.block = this.next();
        }
        this.player.legs().stand();
        this.waited = this.block == null ? this.waited + 1 : 0;
        if (this.waited > SETTLE || this.player.tickCount > this.until) {
            this.giveUp();
            return false;
        }
        if (this.block != null && this.player.hands().dig(this.block)) {
            this.block = null;
        }
        return true;
    }

    /** The next thing he has to go to, because he does not reach it from here. As long as there is more to dig, he first digs. */
    @Nullable
    private ItemEntity lying(int missing) {
        AABB reach = this.player.getBoundingBox().inflate(0.9, 0.4, 0.9);
        var around = this.player.level().getEntitiesOfClass(ItemEntity.class, this.player.getBoundingBox().inflate(WIDE + 1.0, 1.0, WIDE + 1.0),
                item -> item.isAlive() && item.onGround() && this.player.hands().backpack().wants(item.getItem()));
        int there = around.stream().mapToInt(item -> item.getItem().getCount()).sum();
        return there < missing && this.next() != null ? null : around.stream().filter(item -> !item.getBoundingBox().intersects(reach))
                .min(Comparator.comparingDouble(this.player::distanceToSqr)).orElse(null);
    }

    /** The closest soft block at the height of his feet. When all of them are gone he goes one block deeper. */
    @Nullable
    private BlockPos next() {
        Terrain terrain = new Terrain(this.player, false);
        BlockPos feet = Hunter.cell(this.player);
        for (int away = 1; away <= WIDE; away++) {
            for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-away, 0, -away), feet.offset(away, 0, away))) {
                // He has to see it, so the one in front of it has to be gone first
                BlockPos before = pos.offset(Integer.signum(feet.getX() - pos.getX()), 0, Integer.signum(feet.getZ() - pos.getZ()));
                boolean open = terrain.free(pos.getX(), pos.getY() + 1, pos.getZ()) && terrain.free(before.getX(), before.getY(), before.getZ());
                if (!pos.equals(feet) && open && this.isSoft(terrain, pos)) {
                    return pos.immutable();
                }
            }
        }
        return this.spot != null && feet.getY() > this.spot.getY() - DEEP && this.goesDown(terrain, feet) ? feet.below() : null;
    }

    /** How much there is to get around this place. */
    private int yield(Terrain terrain, BlockPos place) {
        if (!this.goesDown(terrain, place)) {
            return 0;
        }
        int count = 0;
        for (BlockPos pos : BlockPos.betweenClosed(place.offset(-1, -1, -1), place.offset(1, -1, 1))) {
            count += terrain.free(pos.getX(), pos.getY() + 1, pos.getZ()) && this.isSoft(terrain, pos) ? 1 : 0;
        }
        return count;
    }

    /** Whether he can dig away the block he stands on without falling into a cave. */
    private boolean goesDown(Terrain terrain, BlockPos feet) {
        return this.isSoft(terrain, feet.below()) && (terrain.at(feet.getX(), feet.getY() - 2, feet.getZ()) & Terrain.FLOOR) != 0;
    }

    private boolean isSoft(Terrain terrain, BlockPos pos) {
        BlockState state = this.player.level().getBlockState(pos);
        return this.player.hands().backpack().canDigUp(state) && terrain.clear(pos.getX(), pos.getY(), pos.getZ()) < SOFT;
    }
}

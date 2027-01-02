package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.hunt.Hunter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Notices whoever wants to get somewhere but stays around the same place, no matter whether he stands still there or is pushed
 * around in circles. Somebody who fights is busy and does not count.
 */
final class Stalls {
    private static final int SECONDS = 15;
    private static final double AROUND = 4.0;

    private record Moment(Vec3 place, boolean wants, String doing) {
    }

    private final String title;
    private final Map<UUID, Deque<Moment>> moments = new HashMap<>();
    private final Map<UUID, Integer> since = new HashMap<>();
    private int seconds;
    private int count;
    private int clock;

    Stalls(String title) {
        this.title = title;
    }

    /** Seconds of all of them together. */
    int seconds() {
        return this.seconds;
    }

    int count() {
        return this.count;
    }

    /** Every tick. */
    void look(Collection<NemesisPlayer> bodies) {
        if (this.clock++ % 20 != 0) {
            return;
        }
        for (NemesisPlayer body : bodies) {
            Hunter hunter = body.nemesisBrain().hunter();
            if (!body.isAlive()) {
                this.moments.remove(body.getUUID());
                this.since.remove(body.getUUID());
                continue;
            }
            Deque<Moment> last = this.moments.computeIfAbsent(body.getUUID(), id -> new ArrayDeque<>());
            boolean fights = body.nemesisBrain().isFighting() && body.nemesisBrain().target() != null && body.nemesisBrain().target().distanceTo(body) < 6.0F;
            last.addLast(new Moment(body.position(), hunter.navigator().isAsked() && !fights, hunter.activity().name()));
            if (last.size() > SECONDS) {
                last.removeFirst();
            }
            if (last.size() == SECONDS && this.stands(last)) {
                this.seconds++;
                int so = this.since.merge(body.getUUID(), 1, Integer::sum);
                if (so == 1 || so % 30 == 0) {
                    this.count += so == 1 ? 1 : 0;
                    this.tell(body, last, so);
                }
            } else {
                this.since.remove(body.getUUID());
            }
        }
    }

    private boolean stands(Deque<Moment> last) {
        if (last.stream().filter(Moment::wants).count() < SECONDS * 0.8) {
            return false;
        }
        Vec3 sum = Vec3.ZERO;
        for (Moment moment : last) {
            sum = sum.add(moment.place);
        }
        Vec3 middle = sum.scale(1.0 / last.size());
        return last.stream().allMatch(moment -> moment.place.distanceTo(middle) < AROUND);
    }

    private void tell(NemesisPlayer body, Deque<Moment> last, int so) {
        BlockPos feet = Hunter.cell(body);
        StringBuilder blocks = new StringBuilder();
        for (int y = 3; y >= -2; y--) {
            BlockState state = body.level().getBlockState(feet.above(y));
            blocks.append(' ').append(state.getBlock().getDescriptionId().replace("block.minecraft.", ""));
            if (!state.getFluidState().isEmpty()) {
                blocks.append('~').append(state.getFluidState().getAmount());
            }
        }
        BlockPos goal = body.nemesisBrain().hunter().navigator().goal();
        int close = body.level().getEntities(body, new AABB(body.blockPosition()).inflate(1.5)).size();
        Vec3 moved = body.position().subtract(last.getFirst().place);
        ProjectNemesis.LOGGER.info(String.format(Locale.ROOT, "[Stalled] %s: %s for %d s at %.1f %.1f %.1f, %s %s, %s, goal %s (%s), %d others next to him, %d blocks to build with, moved %.1f %.1f %.1f, speed %.2f %.2f %.2f, blocks%s",
                this.title, body.getGameProfile().getName(), SECONDS + so - 1, body.getX(), body.getY(), body.getZ(), last.getLast().doing, body.nemesisBrain().mission().role(),
                body.nemesisBrain().hunter().navigator().story(), goal == null ? "none" : goal.subtract(feet).toShortString(), goal == null ? "" : "from him", close,
                body.hands().backpack().blockCount(), moved.x, moved.y, moved.z, body.getDeltaMovement().x, body.getDeltaMovement().y, body.getDeltaMovement().z, blocks));
    }
}

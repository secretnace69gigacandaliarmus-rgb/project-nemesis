package com.projectnemesis.hunt;

import net.minecraft.core.BlockPos;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * A way through the world, block by block.
 *
 * @param complete whether it ends at the goal, otherwise only closer to it
 * @param goal     what it was searched for
 * @param blocks   so many blocks he needs to build it
 */
record Path(List<Step> steps, boolean complete, BlockPos goal, int blocks) {
    /** RAFT: he puts a block into the water next to something solid and climbs onto it. */
    enum Kind { WALK, UP, DOWN, LEAP, BRIDGE, PILLAR, DIG_DOWN, CLIMB, SWIM, RAFT }

    /** The block his feet go to, and how he gets there. */
    record Step(BlockPos pos, Kind kind) {
    }

    int size() {
        return this.steps.size();
    }

    Step get(int index) {
        return this.steps.get(index);
    }

    /** How many steps of each kind, for the log. */
    String describe() {
        Map<Kind, Integer> counts = new EnumMap<>(Kind.class);
        this.steps.forEach(step -> counts.merge(step.kind(), 1, Integer::sum));
        return counts.toString();
    }
}

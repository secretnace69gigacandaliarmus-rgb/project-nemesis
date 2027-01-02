package com.projectnemesis.hunt;

import com.projectnemesis.config.NemesisConfig;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Finds a way for the body of a player: walking, jumping, swimming, climbing, and if it has to be, digging and building.
 * All costs are ticks, so he compares the time a detour takes with the time it takes to dig (A* search).
 *
 * <p>The search is cut into slices of a fixed length, so it never holds up the server. If the goal is too far away or not
 * loaded, the result is the way to the best place found so far.
 */
final class PathFinder {
    private static final double WALK = 3.6;
    private static final double DIAGONAL = 5.1;
    private static final double SWIM = 9.0;
    /** For water that lies above somebody in a cave. Diving there leads nowhere, he has to dig from the shore. */
    private static final double SWIM_IN_VAIN = 45.0;
    private static final double JUMP_UP = 3.5;
    private static final double BRIDGE = 15.0;
    private static final double PILLAR = 13.0;
    /** For every block, and once for climbing out of the water. */
    private static final double RAFT = 14.0;
    private static final double[] FALL = {0.0, 3.0, 5.0, 7.0};
    /** From higher up it hurts. So many ticks of running around are better than to lose half a heart. */
    private static final double HURTS = 35.0;
    /** Extra ticks for a tower where somebody else builds one already. */
    private static final double CROWDED = 10.0;
    /** Extra ticks for a jump that ends badly if he misses. */
    private static final double RISK = 14.0;
    private static final int MAX_WATER_FALL = 24;
    /** Ticks he may keep his head under water. His breath lasts for 300. For somebody at the bottom of the sea he risks more. */
    private static final int BREATH = 140;
    private static final int LONG_BREATH = 220;
    /** Digging without the feet on the ground takes five times as long. */
    private static final double FLOATING = 5.0;
    /** If the roof above somebody can be dug through while holding his breath, the way leads through the water. */
    private static final double THIN_ROOF = 130.0;
    /** Prefers ways that lead straight to the goal. Slightly longer ways are fine if they are found much earlier. */
    private static final double GREED = 1.4;
    private static final double RISE = 6.0;
    private static final double SINK = 3.0;
    private static final double TUNNEL = 40.0;
    /** Level of patience from which on he digs wherever he is. */
    private static final int TUNNELS = 2;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[][] CORNERS = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    private final Terrain terrain;
    private final BlockPos goal;
    private final double radius;
    private final int limit;
    private final Quarry.Stock stock;
    private final int blocks;
    /** So many half hearts he may lose on the way by jumping down. */
    private final int mayLose;
    /** From here on he is close enough to go down to somebody in a cave. Every pit before that would only be a detour. */
    private static final int NEAR = 12;
    /** Around somebody below a lake, the water is of no use. */
    private static final int IN_VAIN = 24;

    /** Expected ticks for one block up or down. */
    private double rise = RISE;
    private double sink = SINK;
    private double swim = SWIM;
    /** Expected ticks for one block sideways in a tunnel of his own. */
    private double tunnel = TUNNEL;
    /** The surface above the goal, as far as it is below the place where he starts. */
    private int cover;
    private final int startY;
    private final boolean goalWet;
    /** He gets there by diving, although the place itself may be dry. */
    private boolean sunken;
    private int breath = BREATH;
    private final Patience patience;

    private final Long2IntOpenHashMap index = new Long2IntOpenHashMap(2048);
    private int count;
    private int[] xs = new int[1024];
    private int[] ys = new int[1024];
    private int[] zs = new int[1024];
    private double[] cost = new double[1024];
    private double[] total = new double[1024];
    private int[] parent = new int[1024];
    private byte[] kind = new byte[1024];
    private short[] placed = new short[1024];
    private int[] place = new int[1024];
    /** Ticks since his head was above water. */
    private short[] dive = new short[1024];
    /** He has dug his way here from under water, so the water has come with him. */
    private boolean[] flooded = new boolean[1024];
    /** Height that counts for the estimate. Diving down does not bring him closer to somebody in a cave. */
    private int[] level = new int[1024];
    /** He has dug a shaft and is still in it. */
    private boolean[] buried = new boolean[1024];
    /** Half hearts he has lost up to here by jumping down. */
    private byte[] lost = new byte[1024];
    private int[] heap = new int[1024];
    private int heapSize;
    private int expanded;
    private int best;
    private double bestDistance = Double.MAX_VALUE;
    private int found = -1;

    /** @param air how long he can still hold his breath, in ticks */
    PathFinder(Terrain terrain, BlockPos start, BlockPos goal, double radius, Quarry.Stock stock, int limit, int air, Patience patience) {
        this.terrain = terrain;
        this.goal = goal;
        this.radius = radius;
        this.stock = stock;
        this.blocks = NemesisConfig.BUILDING.get() ? stock.all() : 0;
        this.limit = limit;
        this.patience = patience;
        this.mayLose = terrain.mayLose();
        this.startY = start.getY();
        this.cover = goal.getY();
        this.index.defaultReturnValue(-1);
        this.goalWet = (terrain.at(goal.getX(), goal.getY(), goal.getZ()) & Terrain.WATER) != 0;
        this.lookAtColumn(start.getY());
        this.offer(start.getX(), start.getY(), start.getZ(), 0.0, -1, Path.Kind.WALK, 0);
        this.dive[0] = (short) Math.max(0, this.breath - air);
    }

    /**
     * Someone in a cave under his feet or on top of a tower can only be reached by digging or building. If he expects that
     * from the beginning, he does not waste time looking for stairs all over the place.
     */
    private void lookAtColumn(int from) {
        int x = this.goal.getX();
        int z = this.goal.getZ();
        int low = Math.min(from, this.goal.getY() - 1);
        int high = Math.max(from, this.goal.getY() + 2);
        int seen = 0;
        int solid = 0;
        double digging = 0.0;
        double digDown = 0.0;
        double roof = 0.0;
        int water = 0;
        boolean open = true;
        for (int y = low; y <= Math.min(high, low + 120); y++) {
            int cell = this.terrain.at(x, y, z);
            if ((cell & Terrain.UNLOADED) != 0) {
                continue;
            }
            seen++;
            if (y > this.goal.getY()) {
                if ((cell & Terrain.WATER) != 0) {
                    water++;
                } else if (water == 0) {
                    roof += Math.min(1000.0, this.terrain.clearDiving(x, y, z));
                } else if ((cell & Terrain.SOLID) != 0) {
                    open = false;
                }
            }
            if ((cell & Terrain.SOLID) != 0) {
                double ticks = Math.min(120.0, this.terrain.clear(x, y, z));
                solid++;
                digging += ticks;
                if (y > this.goal.getY() + 1) {
                    digDown += ticks;
                    this.cover = y + 1;
                }
            }
        }
        if (water > 0 && !this.goalWet) {
            this.sunken = open && roof < THIN_ROOF && roof + water * 7.0 < LONG_BREATH;
            this.swim = this.sunken ? SWIM : SWIM_IN_VAIN;
        }
        if (this.sunken || this.goalWet) {
            this.breath = LONG_BREATH;
        }
        if (seen < 4) {
            return;
        }
        this.sink = SINK + 0.85 * digDown / Math.max(1, this.cover - this.goal.getY());
        if (solid > 0) {
            this.tunnel = 1.6 * digging / solid;
        }
        this.rise = RISE + 0.5 * PILLAR * (1.0 - solid / (double) seen);
    }

    /** Works for some time. Returns true when it is finished. */
    boolean search(long nanos) {
        long end = System.nanoTime() + nanos;
        while (this.heapSize > 0 && this.found < 0 && this.expanded < this.limit) {
            int node = this.poll();
            this.expanded++;
            double distance = this.distance(node);
            if (distance <= this.radius) {
                this.found = node;
                return true;
            }
            double left = this.estimate(this.xs[node], this.level[node], this.zs[node], this.buried[node]);
            boolean inVain = this.inVain(this.xs[node], this.zs[node])
                    && (this.isUnder(node) || (this.terrain.at(this.xs[node], this.ys[node], this.zs[node]) & Terrain.WATER) != 0);
            if (left < this.bestDistance - 0.5 && !inVain && !this.patience.avoids(this.xs[node], this.ys[node], this.zs[node])) {
                this.bestDistance = left;
                this.best = node;
            }
            this.expand(node);
            if ((this.expanded & 7) == 0 && System.nanoTime() > end) {
                return false;
            }
        }
        return true;
    }

    private boolean inVain(int x, int z) {
        return this.swim > SWIM && Math.max(Math.abs(x - this.goal.getX()), Math.abs(z - this.goal.getZ())) <= IN_VAIN;
    }

    private double swim(int x, int z) {
        return this.inVain(x, z) ? this.swim : SWIM;
    }

    /** Ticks for the next place on the same level: on foot, or through the water with or against the current. */
    private double pace(int x, int y, int z, int dx, int dz) {
        int feet = this.terrain.at(x, y, z);
        boolean diagonal = dx != 0 && dz != 0;
        if ((feet & (Terrain.WATER | Terrain.RUNS)) == 0) {
            return diagonal ? DIAGONAL : WALK;
        }
        double still = (feet & Terrain.WATER) != 0 ? this.swim(x, z) : SWIM;
        return still * (diagonal ? 1.41 : 1.0) * this.terrain.against(x, y, z, dx, dz);
    }

    /** Whether his head is under water there. */
    private boolean isUnder(int node) {
        return this.flooded[node] || (this.terrain.at(this.xs[node], this.ys[node] + 1, this.zs[node]) & Terrain.WATER) != 0;
    }

    /** How many places it has looked at, for tests. */
    int nodes() {
        return this.expanded;
    }

    private double distance(int node) {
        double dx = this.xs[node] - this.goal.getX();
        double dy = this.ys[node] - this.goal.getY();
        double dz = this.zs[node] - this.goal.getZ();
        return Math.sqrt(dx * dx + dy * dy * 1.5 + dz * dz);
    }

    @Nullable
    Path result() {
        int node = this.found >= 0 ? this.found : this.best;
        if (this.parent[node] < 0 && this.found < 0) {
            return null;
        }
        List<Path.Step> steps = new ArrayList<>();
        for (int at = node; at >= 0; at = this.parent[at]) {
            steps.add(new Path.Step(new BlockPos(this.xs[at], this.ys[at], this.zs[at]), Path.Kind.values()[this.kind[at]]));
        }
        Collections.reverse(steps);
        return new Path(steps, this.found >= 0, this.goal, this.placed[node]);
    }

    // ------------------------------------------------------------------ Where he can go from here

    private void expand(int node) {
        int x = this.xs[node];
        int y = this.ys[node];
        int z = this.zs[node];
        Terrain t = this.terrain;
        boolean wet = (t.at(x, y, z) & Terrain.WATER) != 0 || this.flooded[node];
        boolean firm = (t.at(x, y - 1, z) & Terrain.FLOOR) != 0 || this.kind[node] == Path.Kind.BRIDGE.ordinal() || this.kind[node] == Path.Kind.PILLAR.ordinal()
                || this.kind[node] == Path.Kind.RAFT.ordinal();
        int used = this.placed[node];

        for (int[] side : SIDES) {
            this.sideways(node, x, y, z, side[0], side[1], wet, firm, used);
        }
        for (int[] corner : CORNERS) {
            int tx = x + corner[0];
            int tz = z + corner[1];
            boolean raised = ((t.at(x, y, z) | t.at(tx, y, tz) | t.at(tx, y, z) | t.at(x, y, tz)) & Terrain.RAISED) != 0;
            if (raised && !(t.free(x, y + 2, z) && t.free(tx, y + 2, tz) && t.free(tx, y + 2, z) && t.free(x, y + 2, tz)) || (t.at(x, y, z) & Terrain.OPEN) != 0) {
                continue;
            }
            if (t.free(tx, y, tz) && t.free(tx, y + 1, tz) && t.stands(tx, y, tz)
                    && t.free(tx, y, z) && t.free(tx, y + 1, z) && t.free(x, y, tz) && t.free(x, y + 1, tz)
                    && ((t.at(tx, y, z) | t.at(x, y, tz) | t.at(tx, y, tz)) & Terrain.DOOR) == 0) {
                boolean swims = (t.at(tx, y, tz) & Terrain.WATER) != 0;
                this.offer(tx, y, tz, this.cost[node] + this.pace(tx, y, tz, corner[0], corner[1]), node, swims ? Path.Kind.SWIM : Path.Kind.WALK, used);
            }
        }
        this.upwards(node, x, y, z, wet, firm, used);
        this.downwards(node, x, y, z, wet, used);
    }

    private void sideways(int node, int x, int y, int z, int dx, int dz, boolean wet, boolean firm, int used) {
        Terrain t = this.terrain;
        if (!t.leaves(x, y, z, dx, dz)) {
            return;
        }
        int tx = x + dx;
        int tz = z + dz;
        double here = this.cost[node];
        boolean dives = this.isUnder(node);
        double body = dives ? t.clearDiving(tx, y, tz) + t.clearDiving(tx, y + 1, tz) : t.enter(tx, y, tz, dx, dz) + t.clear(tx, y + 1, tz);
        if (body > 0.0 && wet && !firm) {
            if (dives) {
                // Floating under water he would need 25 times as long
                return;
            }
            body *= FLOATING;
        }
        int feet = t.at(tx, y, tz);
        if (((feet | t.at(x, y, z)) & Terrain.RAISED) != 0) {
            // On a slab or in deep snow his head is higher
            body += t.clear(tx, y + 2, tz) + t.clear(x, y + 2, z);
        }
        if (wet && !dives && used < this.blocks && this.goal.getY() > y + 1 && !this.inVain(tx, tz)) {
            this.raft(node, x, y, z, tx, tz, used);
        }
        if (body < Terrain.IMPOSSIBLE) {
            if (t.stands(tx, y, tz)) {
                boolean swims = (feet & Terrain.WATER) != 0;
                this.offer(tx, y, tz, here + body + this.pace(tx, y, tz, dx, dz), node, swims ? Path.Kind.SWIM : Path.Kind.WALK, used);
            } else {
                // Down over the edge
                for (int d = 1; d <= MAX_WATER_FALL; d++) {
                    int cell = t.at(tx, y - d, tz);
                    boolean hole = (cell & (Terrain.HATCH | Terrain.OPEN)) == (Terrain.HATCH | Terrain.OPEN);
                    if (!hole && (cell & (Terrain.SOLID | Terrain.HARMFUL | Terrain.UNLOADED)) != 0) {
                        break;
                    }
                    boolean water = (cell & Terrain.WATER) != 0;
                    int harm = water ? 0 : harm(d);
                    boolean lands = this.lost[node] + harm <= this.mayLose && t.stands(tx, y - d, tz);
                    if (lands || water) {
                        this.offer(tx, y - d, tz, here + body + WALK + (d < FALL.length ? FALL[d] : 5.0 + d + harm * HURTS), node, Path.Kind.DOWN, used);
                        break;
                    }
                }
                int gap = t.at(tx, y - 1, tz);
                boolean inVain = this.inVain(tx, tz) && this.overWater(tx, y, tz);
                if (firm && used < this.blocks && (gap & (Terrain.SOLID | Terrain.UNLOADED | Terrain.CLUTTER)) == 0 && !inVain) {
                    this.offer(tx, y, tz, here + body + BRIDGE + this.stock.price(used), node, Path.Kind.BRIDGE, used + 1);
                }
                if (firm && body == 0.0) {
                    this.leap(node, x, y, z, dx, dz, used);
                }
            }
        }
        // Up one block. Whoever hangs above the end of a ladder or a vine cannot jump.
        boolean jumps = firm || wet || (t.at(x, y, z) & (Terrain.CLIMB | Terrain.LOW | Terrain.RUNG)) != 0;
        if (jumps && (feet & Terrain.FLOOR) != 0 && (feet & Terrain.HARMFUL) == 0 && (wet || t.jumpsTo(x, y, z, tx, y + 1, tz))) {
            double head = dives ? t.clearDiving(tx, y + 1, tz) + t.clearDiving(tx, y + 2, tz) + t.clearDiving(x, y + 2, z)
                    : t.clear(tx, y + 1, tz) + t.clear(tx, y + 2, tz) + t.clear(x, y + 2, z);
            if ((t.at(tx, y + 1, tz) & Terrain.RAISED) != 0) {
                head += t.clear(tx, y + 3, tz);
            }
            if (head < Terrain.IMPOSSIBLE && !(dives && !firm && head > 0.0)) {
                this.offer(tx, y + 1, tz, here + head + WALK + (wet ? 6.0 : JUMP_UP), node, Path.Kind.UP, used);
            }
        }
    }

    /** Half hearts somebody loses who falls so far. */
    private static int harm(int blocks) {
        return Math.max(0, blocks - FALL.length + 1);
    }

    /** Floating on the surface he can build himself a place to stand on, if there is anything the first block can hold on to. */
    private void raft(int node, int x, int y, int z, int tx, int tz, int used) {
        Terrain t = this.terrain;
        if ((t.at(tx, y, tz) & (Terrain.WATER | Terrain.CLUTTER)) != Terrain.WATER || (t.at(tx, y + 1, tz) & Terrain.WATER) != 0
                || !t.free(tx, y + 1, tz) || !t.free(tx, y + 2, tz) || !t.free(x, y + 1, z) || !t.free(x, y + 2, z)) {
            return;
        }
        int needed = t.anchor(tx, y, tz);
        if (needed > 0 && used + needed <= this.blocks) {
            this.offer(tx, y + 1, tz, this.cost[node] + RAFT * (needed + 1) + this.stock.price(used) * needed, node, Path.Kind.RAFT, used + needed);
        }
    }

    /** How many steps lead straight to this place, so he can take a run-up. */
    private int runUp(int node, int dx, int dz) {
        int steps = 0;
        for (int at = node; steps < 3; at = this.parent[at], steps++) {
            int before = this.parent[at];
            if (before < 0 || this.xs[at] - this.xs[before] != dx || this.zs[at] - this.zs[before] != dz || this.ys[at] != this.ys[before]
                    || this.kind[at] != Path.Kind.WALK.ordinal()) {
                break;
            }
        }
        return steps;
    }

    /** Whether a fall into this gap would be more than a small detour. */
    private boolean dangerous(int x, int y, int z) {
        for (int d = 1; d <= 4; d++) {
            int cell = this.terrain.at(x, y - d, z);
            if ((cell & (Terrain.HARMFUL | Terrain.UNLOADED)) != 0) {
                return true;
            }
            if ((cell & (Terrain.SOLID | Terrain.WATER)) != 0) {
                return false;
            }
        }
        return true;
    }

    private boolean overWater(int x, int y, int z) {
        for (int d = 1; d <= 8; d++) {
            int cell = this.terrain.at(x, y - d, z);
            if ((cell & (Terrain.WATER | Terrain.SOLID)) != 0) {
                return (cell & Terrain.WATER) != 0;
            }
        }
        return false;
    }

    /** Jumps over a gap of one or two blocks. The wider one needs a run-up. */
    private void leap(int node, int x, int y, int z, int dx, int dz, int used) {
        Terrain t = this.terrain;
        if (!t.free(x, y + 2, z) || !t.free(x + dx, y + 2, z + dz)) {
            return;
        }
        int runUp = this.runUp(node, dx, dz);
        double risk = this.dangerous(x + dx, y, z + dz) ? RISK : 0.0;
        for (int d = 2; d <= 3 && runUp >= (d - 1) * (risk > 0.0 ? 1.5 : 1.0); d++) {
            int tx = x + dx * d;
            int tz = z + dz * d;
            if (!t.free(tx, y, tz) || !t.free(tx, y + 1, tz) || !t.free(tx, y + 2, tz)) {
                return;
            }
            if ((t.at(tx, y - 1, tz) & (Terrain.FLOOR | Terrain.HARMFUL)) == Terrain.FLOOR && t.feet(tx, y, tz) - t.feet(x, y, z) < 0.3) {
                this.offer(tx, y, tz, this.cost[node] + 5.0 + 3.2 * d + risk, node, Path.Kind.LEAP, used);
                return;
            }
        }
    }

    private void upwards(int node, int x, int y, int z, boolean wet, boolean firm, int used) {
        Terrain t = this.terrain;
        double here = this.cost[node];
        boolean climbs = (t.at(x, y, z) & (Terrain.CLIMB | Terrain.RUNG)) != 0;
        if (climbs || wet) {
            double head = t.through(x, y + 2, z);
            int next = t.at(x, y + 1, z);
            boolean room = t.free(x, y + 1, z) || (next & Terrain.HATCH) != 0;
            if (head < Terrain.IMPOSSIBLE && room && ((next & (Terrain.CLIMB | Terrain.WATER)) != 0 || climbs)) {
                this.offer(x, y + 1, z, here + head + 6.0, node, climbs ? Path.Kind.CLIMB : Path.Kind.SWIM, used);
            }
        }
        if (firm && !wet && used < this.blocks && this.canBuildUp(node, x, y, z)) {
            // A slab or a carpet has to go first, otherwise there is no room for the block under his feet
            double head = t.clear(x, y + 2, z) + (this.parent[node] < 0 ? t.clear(x, y, z) : 0.0) + t.sweep(x, y, z) + t.lift(x, y + 2, z);
            if (head < Terrain.IMPOSSIBLE) {
                this.offer(x, y + 1, z, here + head + PILLAR + this.stock.price(used) + (t.isCrowded(x, z) ? CROWDED : 0.0), node, Path.Kind.PILLAR, used + 1);
            }
        }
    }

    /** From honey or deep snow nobody jumps high enough, a glass pane is too thin, and nobody needs a tower that is higher than his goal and everything around it. */
    private boolean canBuildUp(int node, int x, int y, int z) {
        Terrain t = this.terrain;
        int how = this.kind[node];
        boolean onHisOwn = how == Path.Kind.PILLAR.ordinal() || how == Path.Kind.BRIDGE.ordinal() || how == Path.Kind.RAFT.ordinal();
        if (!onHisOwn && (t.feet(x, y, z) < -0.2 || (t.at(x, y - 1, z) & (Terrain.STICKY | Terrain.NARROW)) != 0)) {
            return false;
        }
        if (y <= this.goal.getY()) {
            return true;
        }
        for (int[] side : SIDES) {
            if (!t.free(x + side[0], y, z + side[1]) || !t.free(x + side[0], y + 1, z + side[1])) {
                return true;
            }
        }
        return false;
    }

    private void downwards(int node, int x, int y, int z, boolean wet, int used) {
        Terrain t = this.terrain;
        double here = this.cost[node];
        int below = t.at(x, y - 1, z);
        boolean hatch = (t.at(x, y, z) & Terrain.HATCH) != 0;
        double lid = hatch ? t.through(x, y, z) : t.lift(x, y, z);
        if (lid >= Terrain.IMPOSSIBLE) {
            return;
        }
        if ((below & (Terrain.CLIMB | Terrain.WATER)) != 0 && (below & (Terrain.SOLID | Terrain.HARMFUL)) == 0) {
            this.offer(x, y - 1, z, here + lid + 6.0, node, (below & Terrain.CLIMB) != 0 ? Path.Kind.CLIMB : Path.Kind.SWIM, used);
            return;
        }
        if (lid > 0.0 && (below & Terrain.LOW) != 0) {
            // A carpet on a slab
            this.offer(x, y - 1, z, here + lid + 3.0, node, Path.Kind.DIG_DOWN, used);
            return;
        }
        if ((below & Terrain.SOLID) == 0) {
            return;
        }
        double dig = lid + (wet ? t.clearDiving(x, y - 1, z) : t.through(x, y - 1, z));
        if (dig >= Terrain.IMPOSSIBLE) {
            return;
        }
        for (int d = 1; d <= 4; d++) {
            int cell = d == 1 ? 0 : t.at(x, y - d, z);
            if ((cell & (Terrain.SOLID | Terrain.HARMFUL | Terrain.UNLOADED)) != 0) {
                return;
            }
            int floor = t.at(x, y - d - 1, z);
            if ((floor & Terrain.HARMFUL) != 0) {
                return;
            }
            if ((floor & Terrain.FLOOR) != 0 || (cell & (Terrain.WATER | Terrain.CLIMB)) != 0) {
                this.offer(x, y - d, z, here + dig + 3.0 + 2.0 * d, node, Path.Kind.DIG_DOWN, used);
                return;
            }
        }
    }

    // ------------------------------------------------------------------ Bookkeeping

    private double estimate(int x, int y, int z, boolean underground) {
        int dx = Math.abs(x - this.goal.getX());
        int dz = Math.abs(z - this.goal.getZ());
        double flat = WALK * Math.max(dx, dz) + (DIAGONAL - WALK) * Math.min(dx, dz);
        if (underground && this.patience.level() < TUNNELS) {
            // Digging all the way takes very long, so he tries everything else first
            flat += Math.max(0, Math.max(dx, dz) - 2) * this.tunnel;
        }
        int goalY = this.goal.getY();
        if (y <= goalY) {
            return flat * GREED + (goalY - y) * this.rise;
        }
        int covered = Math.min(y, this.cover);
        if (Math.max(dx, dz) > NEAR) {
            // Far away, a hole in the ground is no progress. He would only have to get out of it again.
            covered = Math.max(covered, Math.min(this.startY, this.cover));
        }
        return flat * GREED + Math.max(0, covered - goalY) * this.sink + Math.max(0, y - this.cover) * SINK;
    }

    private void offer(int x, int y, int z, double newCost, int from, Path.Kind how, int used) {
        int diving = 0;
        int head = this.terrain.at(x, y + 1, z);
        boolean floods = from >= 0 && (head & Terrain.SOLID) != 0 && this.isUnder(from);
        if (from >= 0 && ((head & Terrain.WATER) != 0 || floods)) {
            diving = this.dive[from] + (int) Math.min(1000.0, newCost - this.cost[from]);
            if (diving > this.breath) {
                return;
            }
            // Swimming on the surface is safer than on the ground of the sea
            newCost += 2.0;
        }
        long key = BlockPos.asLong(x, y, z);
        int node = this.index.get(key);
        if (node < 0) {
            node = this.count++;
            if (node == this.xs.length) {
                this.grow();
            }
            this.index.put(key, node);
            this.xs[node] = x;
            this.ys[node] = y;
            this.zs[node] = z;
            this.place[node] = -1;
        } else if (newCost >= this.cost[node] - 1.0E-6) {
            return;
        }
        this.cost[node] = newCost;
        boolean dives = from >= 0 && !this.goalWet && !this.sunken && (floods || ((head | this.terrain.at(x, y, z)) & Terrain.WATER) != 0);
        this.level[node] = dives ? Math.max(y, this.level[from]) : y;
        this.buried[node] = how == Path.Kind.DIG_DOWN || from >= 0 && this.buried[from] && newCost - this.cost[from] > SWIM + JUMP_UP;
        this.total[node] = newCost + this.estimate(x, this.level[node], z, this.buried[node]);
        this.parent[node] = from;
        this.kind[node] = (byte) how.ordinal();
        this.placed[node] = (short) used;
        this.dive[node] = (short) diving;
        this.flooded[node] = floods;
        boolean falls = how == Path.Kind.DOWN && (this.terrain.at(x, y, z) & Terrain.WATER) == 0;
        this.lost[node] = (byte) (from < 0 ? 0 : this.lost[from] + (falls ? harm(this.ys[from] - y) : 0));
        if (this.place[node] < 0) {
            this.place[node] = this.heapSize;
            this.heap[this.heapSize++] = node;
        }
        this.rise(this.place[node]);
    }

    private void grow() {
        int size = this.xs.length * 2;
        this.xs = Arrays.copyOf(this.xs, size);
        this.ys = Arrays.copyOf(this.ys, size);
        this.zs = Arrays.copyOf(this.zs, size);
        this.cost = Arrays.copyOf(this.cost, size);
        this.total = Arrays.copyOf(this.total, size);
        this.parent = Arrays.copyOf(this.parent, size);
        this.kind = Arrays.copyOf(this.kind, size);
        this.placed = Arrays.copyOf(this.placed, size);
        this.place = Arrays.copyOf(this.place, size);
        this.dive = Arrays.copyOf(this.dive, size);
        this.flooded = Arrays.copyOf(this.flooded, size);
        this.level = Arrays.copyOf(this.level, size);
        this.buried = Arrays.copyOf(this.buried, size);
        this.lost = Arrays.copyOf(this.lost, size);
        this.heap = Arrays.copyOf(this.heap, size);
    }

    private int poll() {
        int top = this.heap[0];
        this.place[top] = -1;
        int last = this.heap[--this.heapSize];
        if (this.heapSize > 0) {
            this.heap[0] = last;
            this.place[last] = 0;
            this.sink(0);
        }
        return top;
    }

    private void rise(int at) {
        int node = this.heap[at];
        while (at > 0) {
            int up = at - 1 >> 1;
            int other = this.heap[up];
            if (this.total[other] <= this.total[node]) {
                break;
            }
            this.heap[at] = other;
            this.place[other] = at;
            at = up;
        }
        this.heap[at] = node;
        this.place[node] = at;
    }

    private void sink(int at) {
        int node = this.heap[at];
        while (true) {
            int child = at * 2 + 1;
            if (child >= this.heapSize) {
                break;
            }
            if (child + 1 < this.heapSize && this.total[this.heap[child + 1]] < this.total[this.heap[child]]) {
                child++;
            }
            if (this.total[this.heap[child]] >= this.total[node]) {
                break;
            }
            this.heap[at] = this.heap[child];
            this.place[this.heap[at]] = at;
            at = child;
        }
        this.heap[at] = node;
        this.place[node] = at;
    }
}

package com.projectnemesis.brain.fight;

import java.util.Random;

/**
 * The ground of an imagined fight: one height per block, and some of them are lava. It repeats in all directions, so
 * nobody ever stands at the edge of the world.
 */
public final class Ground {
    public static final int SIZE = 64;
    private static final int MASK = SIZE - 1;
    public static final int PIT = -24;

    private final byte[] height = new byte[SIZE * SIZE];
    private final boolean[] lava = new boolean[SIZE * SIZE];
    /** Water reaches from the ground up to this height, {@link #DRY} without water. */
    private final byte[] water = new byte[SIZE * SIZE];
    private static final byte DRY = -128;
    private static final double SURFACE = 0.12;

    // Result of the last movement
    public double x;
    public double y;
    public double z;
    public boolean hitX;
    public boolean hitZ;
    public boolean hitFloor;

    public Ground() {
        java.util.Arrays.fill(this.water, DRY);
    }

    public static Ground flat() {
        return new Ground();
    }

    /** A random piece of land. {@code roughness} 0 is flat, 1 has walls, steps, pits and lava. */
    public static Ground random(Random random, double roughness) {
        Ground ground = new Ground();
        if (random.nextDouble() < roughness) {
            ground.hills(random);
        }
        int walls = (int) (random.nextDouble() * roughness * 40.0);
        for (int i = 0; i < walls; i++) {
            int x = random.nextInt(SIZE);
            int z = random.nextInt(SIZE);
            int length = random.nextInt(3) == 0 ? 3 + random.nextInt(8) : 1;
            boolean alongX = random.nextBoolean();
            int up = 2 + random.nextInt(4);
            for (int j = 0; j < length; j++) {
                int cell = cell(alongX ? x + j : x, alongX ? z : z + j);
                ground.height[cell] = (byte) Math.min(100, ground.height[cell] + up);
            }
        }
        int pits = random.nextDouble() < roughness * 0.6 ? 1 + random.nextInt(6) : 0;
        for (int i = 0; i < pits; i++) {
            int x = random.nextInt(SIZE);
            int z = random.nextInt(SIZE);
            int width = 1 + random.nextInt(5);
            int depth = 1 + random.nextInt(5);
            boolean hot = random.nextInt(3) == 0;
            for (int a = 0; a < width; a++) {
                for (int b = 0; b < depth; b++) {
                    int cell = cell(x + a, z + b);
                    if (hot) {
                        ground.lava[cell] = true;
                        ground.height[cell] = (byte) (ground.height[cell] - 1);
                    } else {
                        ground.height[cell] = PIT;
                    }
                }
            }
        }
        if (random.nextDouble() < roughness * 0.35) {
            ground.lake(random);
        }
        return ground;
    }

    private void lake(Random random) {
        int cx = random.nextInt(SIZE);
        int cz = random.nextInt(SIZE);
        double size = 2.0 + random.nextDouble() * 9.0;
        for (int x = -12; x <= 12; x++) {
            for (int z = -12; z <= 12; z++) {
                int cell = cell(cx + x, cz + z);
                if (Math.sqrt(x * x * 1.4 + z * z) < size && !this.lava[cell] && this.height[cell] > PIT) {
                    int bank = Math.min(this.height[cell], this.height(cx, cz));
                    this.water[cell] = (byte) bank;
                    this.height[cell] = (byte) (bank - 1 - random.nextInt(3));
                }
            }
        }
    }

    private void hills(Random random) {
        double a = random.nextDouble() * 6.28;
        double b = random.nextDouble() * 6.28;
        double size = 0.6 + random.nextDouble() * 2.2;
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                double wave = Math.sin(x * Math.PI * 4.0 / SIZE + a) + Math.sin(z * Math.PI * 4.0 / SIZE + b)
                        + 0.6 * Math.sin((x + z) * Math.PI * 6.0 / SIZE + a - b);
                this.height[cell(x, z)] = (byte) Math.round(wave * size);
            }
        }
    }

    private static int cell(int x, int z) {
        return (x & MASK) * SIZE + (z & MASK);
    }

    public int height(int x, int z) {
        return this.height[cell(x, z)];
    }

    public boolean lava(int x, int z) {
        return this.lava[cell(x, z)];
    }

    /** How deep a point is below the surface of the water, 0 on dry land. */
    public double depth(double x, double y, double z) {
        byte top = this.water[cell(floor(x), floor(z))];
        return top == DRY ? 0.0 : Math.max(0.0, top - SURFACE - y);
    }

    public boolean wet(int x, int z) {
        return this.water[cell(x, z)] != DRY;
    }

    public void set(int x, int z, int height, boolean lava) {
        this.height[cell(x, z)] = (byte) height;
        this.lava[cell(x, z)] = lava;
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }

    /** The highest ground under a hitbox that is not above its feet. */
    private int support(double x, double z, double half, double feet) {
        int best = -100;
        for (int bx = floor(x - half + 1.0E-7); bx <= floor(x + half - 1.0E-7); bx++) {
            for (int bz = floor(z - half + 1.0E-7); bz <= floor(z + half - 1.0E-7); bz++) {
                int h = this.height(bx, bz);
                if (h <= feet + 1.0E-6 && h > best) {
                    best = h;
                }
            }
        }
        return best;
    }

    private boolean blocked(double x, double z, double half, double feet) {
        for (int bx = floor(x - half + 1.0E-7); bx <= floor(x + half - 1.0E-7); bx++) {
            for (int bz = floor(z - half + 1.0E-7); bz <= floor(z + half - 1.0E-7); bz++) {
                if (this.height(bx, bz) > feet + 1.0E-6) {
                    return true;
                }
            }
        }
        return false;
    }

    public int spawnHeight(double x, double z, double half) {
        int best = -100;
        for (int bx = floor(x - half); bx <= floor(x + half); bx++) {
            for (int bz = floor(z - half); bz <= floor(z + half); bz++) {
                best = Math.max(best, this.height(bx, bz));
            }
        }
        return best;
    }

    /** Moves a hitbox like Minecraft does: first up or down, then along the longer side, then the other one. */
    public void move(double x, double y, double z, double width, double dx, double dy, double dz, double step) {
        double half = width * 0.5;
        this.hitX = false;
        this.hitZ = false;
        this.hitFloor = false;
        double newY = y + dy;
        if (dy <= 0.0) {
            int floor = this.support(x, z, half, y);
            if (newY <= floor) {
                newY = floor;
                this.hitFloor = true;
            }
        }
        boolean xFirst = Math.abs(dx) >= Math.abs(dz);
        double newX = x;
        double newZ = z;
        for (int i = 0; i < 2; i++) {
            if (i == 0 == xFirst) {
                double moved = this.slide(newX, newZ, half, newY, dx, true, step);
                this.hitX = Math.abs(moved - dx) > 1.0E-6;
                newX += moved;
            } else {
                double moved = this.slide(newX, newZ, half, newY, dz, false, step);
                this.hitZ = Math.abs(moved - dz) > 1.0E-6;
                newZ += moved;
            }
        }
        if (step > 0.0 && this.hitFloor) {
            // Large mobs walk up a block without jumping
            int top = -100;
            for (int bx = floor(newX - half + 1.0E-7); bx <= floor(newX + half - 1.0E-7); bx++) {
                for (int bz = floor(newZ - half + 1.0E-7); bz <= floor(newZ + half - 1.0E-7); bz++) {
                    top = Math.max(top, this.height(bx, bz));
                }
            }
            if (top > newY && top <= newY + step) {
                newY = top;
            }
        }
        this.x = newX;
        this.y = newY;
        this.z = newZ;
    }

    private double slide(double x, double z, double half, double feet, double d, boolean alongX, double step) {
        if (Math.abs(d) < 1.0E-9) {
            return d;
        }
        double nx = alongX ? x + d : x;
        double nz = alongX ? z : z + d;
        if (!this.blocked(nx, nz, half, feet + step)) {
            return d;
        }
        double edge = (alongX ? x : z) + (d > 0.0 ? half : -half);
        double target = edge + d;
        double face = d > 0.0 ? Math.floor(target) : Math.ceil(target);
        double allowed = face - edge;
        if (d > 0.0) {
            allowed = Math.max(0.0, Math.min(d, allowed - 1.0E-7));
        } else {
            allowed = Math.min(0.0, Math.max(d, allowed + 1.0E-7));
        }
        double cx = alongX ? x + allowed : x;
        double cz = alongX ? z : z + allowed;
        return this.blocked(cx, cz, half, feet + step) ? 0.0 : allowed;
    }

    /** Whether nothing stands between two points. */
    public boolean sight(double x1, double y1, double z1, double x2, double y2, double z2) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double dz = z2 - z1;
        int steps = (int) Math.ceil(Math.sqrt(dx * dx + dz * dz) / 0.4);
        for (int i = 1; i < steps; i++) {
            double t = i / (double) steps;
            if (this.height(floor(x1 + dx * t), floor(z1 + dz * t)) > y1 + dy * t) {
                return false;
            }
        }
        return true;
    }

    /** Distance until a shot hits the ground or a wall, more than {@code length} if it does not. */
    public double wall(double x, double y, double z, double vx, double vy, double vz, double length) {
        int steps = Math.max(1, (int) Math.ceil(length / 0.4));
        for (int i = 1; i <= steps; i++) {
            double t = i / (double) steps;
            if (y + vy * t < this.height(floor(x + vx * t), floor(z + vz * t))) {
                return length * t;
            }
        }
        return length + 1.0;
    }

    private static final double[] HIDE_AT = {1.2, 2.4, 3.6, 4.8};

    /** Looks for the next place where the opponent cannot see him, and for one from which he sees the opponent. Needs {@link #look} first. */
    public void cover(double x, double y, double z, double fx, double fz, double foeX, double foeY, double foeZ, double foeEye, Surroundings out) {
        out.cover = out.peek = Surroundings.VIEW;
        out.coverOctant = out.peekOctant = -1;
        boolean seen = this.sight(foeX, foeY + foeEye, foeZ, x, y + 1.6, z) || this.sight(foeX, foeY + foeEye, foeZ, x, y + 0.7, z);
        if (!seen) {
            out.cover = 0.0F;
        }
        if (out.sight) {
            out.peek = 0.0F;
        }
        double lx = fz;
        double lz = -fx;
        for (int octant = 0; octant < 8; octant++) {
            double free = Math.min(out.clear[octant], out.drop[octant]) - 0.4;
            double f = Math.cos(octant * Math.PI / 4.0);
            double l = Math.sin(octant * Math.PI / 4.0);
            double dx = fx * f + lx * l;
            double dz = fz * f + lz * l;
            for (double away : HIDE_AT) {
                if (away > free || away >= out.cover && away >= out.peek) {
                    break;
                }
                double px = x + dx * away;
                double pz = z + dz * away;
                double feet = Math.max(this.height(floor(px), floor(pz)), y - 3.0);
                if (away < out.cover && !this.sight(foeX, foeY + foeEye, foeZ, px, feet + 1.6, pz)
                        && !this.sight(foeX, foeY + foeEye, foeZ, px, feet + 0.7, pz)) {
                    out.cover = (float) away;
                    out.coverOctant = octant;
                }
                if (away < out.peek && this.sight(px, feet + 1.62, pz, foeX, foeY + 1.2, foeZ)) {
                    out.peek = (float) away;
                    out.peekOctant = octant;
                }
            }
        }
    }

    /** Walls and drops in eight directions. {@code fx, fz} points at the opponent. */
    public void look(double x, double y, double z, double fx, double fz, Surroundings out) {
        double diagonal = Math.sqrt(0.5);
        double lx = fz;
        double lz = -fx;
        for (int octant = 0; octant < 8; octant++) {
            double f = octant == 0 ? 1 : octant == 1 || octant == 7 ? diagonal : octant == 2 || octant == 6 ? 0 : octant == 4 ? -1 : -diagonal;
            double l = octant == 0 || octant == 4 ? 0 : octant == 2 ? 1 : octant == 6 ? -1 : octant < 4 ? diagonal : -diagonal;
            this.walk(x, y, z, fx * f + lx * l, fz * f + lz * l, out, octant);
        }
    }

    private void walk(double x, double y, double z, double dx, double dz, Surroundings out, int octant) {
        float clear = Surroundings.VIEW;
        float drop = Surroundings.VIEW;
        float shore = Surroundings.VIEW;
        double level = Math.min(y, this.support(x, z, 0.3, y));
        boolean swims = this.wet(floor(x), floor(z)) && this.depth(x, y, z) > 0.0;
        if (swims) {
            level = Math.max(level, Math.floor(y + this.depth(x, y, z)));
        }
        for (double s = 0.5; s <= Surroundings.VIEW; s += 0.5) {
            int bx = floor(x + dx * s);
            int bz = floor(z + dz * s);
            boolean wet = this.wet(bx, bz);
            int h = wet ? this.water[cell(bx, bz)] : this.height(bx, bz);
            if (wet != swims && shore == Surroundings.VIEW) {
                shore = (float) (s - 0.25);
            }
            if (h > level + 1.01) {
                clear = (float) (s - 0.25);
                break;
            }
            if (this.lava(bx, bz) || h < level - 3.5) {
                drop = (float) (s - 0.25);
                break;
            }
            level = h;
        }
        out.clear[octant] = clear;
        out.drop[octant] = drop;
        out.shore[octant] = shore;
    }

    /** What is behind the opponent, seen along the line from this fighter. */
    public void lookBehind(double x, double y, double z, double fx, double fz, Surroundings out) {
        Surroundings probe = new Surroundings();
        this.walk(x, y, z, fx, fz, probe, 0);
        out.foeWall = probe.clear[0];
        out.foeDrop = probe.drop[0];
    }
}

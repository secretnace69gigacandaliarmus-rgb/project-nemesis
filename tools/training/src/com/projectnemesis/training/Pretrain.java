package com.projectnemesis.training;

import com.projectnemesis.brain.dream.Dojo;
import com.projectnemesis.brain.dream.Policy;
import com.projectnemesis.brain.dream.Returns;
import com.projectnemesis.brain.dream.Sparring;
import com.projectnemesis.brain.fight.Body;
import com.projectnemesis.brain.fight.Choice;
import com.projectnemesis.brain.fight.Senses;
import com.projectnemesis.brain.net.Cortex;
import com.projectnemesis.brain.net.Kernel;
import com.projectnemesis.brain.net.Layer;
import com.projectnemesis.brain.net.Region;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Trains the instinct that ships with the mod: the shared cortex, one region for fights with players, one for those with
 * guns, one for mobs, and one that knows how an average human fights. Runs outside of the game.
 *
 * <p>All kinds of fights are trained at the same time, because they share the cortex. The method is proximal policy
 * optimization, the same that he uses in the game to practice against somebody he has met.
 */
public final class Pretrain {
    static final int STEPS = 32;
    static final int S = Senses.SIZE;
    static final int F = Cortex.WIDTH;
    static final int H = Region.HIDDEN;
    static final int O = Policy.SIZE;
    private static final int MINI = 4400;
    private static final int COPIES = 384;
    private static final int EPOCHS = 3;

    /** One kind of fights. */
    static final class Discipline {
        final String name;
        final int region;
        final Dojo dojo;
        final int[] tally = new int[3];
        int row;

        Discipline(String name, int region, int slots, int perFight, long seed, Dojo.Partner partner) {
            this.name = name;
            this.region = region;
            this.dojo = new Dojo(slots, perFight, seed, partner);
            this.dojo.judge(slot -> this.tally[slot.fight.won ? 0 : slot.fight.lost ? 1 : 2]++);
        }

        String result() {
            int sum = Math.max(1, this.tally[0] + this.tally[1] + this.tally[2]);
            String line = String.format("%s %d/%d", this.name, this.tally[0] * 100 / sum, this.tally[1] * 100 / sum);
            Arrays.fill(this.tally, 0);
            return line;
        }
    }

    public static void main(String[] args) throws Exception {
        Kernel.use(new NativeKernel(args[0]));
        File dir = new File(args[1]);
        double hours = Double.parseDouble(args[2]);
        double windDown = Double.parseDouble(args[3]);
        dir.mkdirs();
        long seed = System.nanoTime();
        Random random = new Random(seed);
        File save = new File(dir, "instinct.bin");
        Brain brain = save.exists() ? new Brain().read(save) : new Brain().random(random);
        List<Brain> old = new ArrayList<>();
        old.add(brain.copy());
        PrintWriter log = new PrintWriter(new FileWriter(new File(dir, "log.txt"), true), true);
        ExecutorService threads = Executors.newFixedThreadPool(2, task -> {
            Thread thread = new Thread(task);
            thread.setDaemon(true);
            return thread;
        });

        Sparring sparring = new Sparring(random);
        // The order matters: kinds with the same region have to follow each other
        List<Discipline> kinds = List.of(
                new Discipline("duel", 0, 208, 1, random.nextLong(), (slot, r) -> sparring.duel(slot, r, r.nextInt(10) < 4)),
                new Discipline("battle", 0, 20, 6, random.nextLong(), (slot, r) -> sparring.battle(slot, r, false)),
                new Discipline("guns", 1, 304, 1, random.nextLong(), (slot, r) -> sparring.guns(slot, r, r.nextInt(10) < 4)),
                new Discipline("gun battle", 1, 28, 6, random.nextLong(), (slot, r) -> sparring.battle(slot, r, true)),
                new Discipline("mobs", 2, 160, 1, random.nextLong(), sparring::mobs),
                new Discipline("together", 2, 28, 4, random.nextLong(), sparring::together));
        int rows = 0;
        int[] regionStart = new int[4];
        int[] regionRows = new int[3];
        for (Discipline kind : kinds) {
            kind.row = rows;
            rows += kind.dojo.rows;
            regionRows[kind.region] += kind.dojo.rows;
            regionStart[kind.region + 1] = rows;
        }
        final int n = rows;
        int total = STEPS * n;
        float[] obs = new float[total * S];
        int[][] mask = new int[3][total];
        int[][] act = new int[3][total];
        boolean[] valid = new boolean[total];
        float[] logs = new float[total];
        float[] values = new float[total + n];
        float[] rewards = new float[total];
        boolean[] over = new boolean[total];
        float[] advantages = new float[total];
        float[] results = new float[total];

        int memory = 8192;
        float[] copyObs = new float[memory * S];
        int[] copyAct = new int[memory * 6];
        int copyCount = 0;
        int copyAt = 0;

        float[] view = new float[n * S];
        float[] middle = new float[n * F];
        float[] features = new float[n * F];
        float[] hidden = new float[n * H];
        float[] out = new float[n * O];

        int batch = MINI + COPIES + 64;
        float[] bObs = new float[batch * S];
        float[] bMiddle = new float[batch * F];
        float[] bFeatures = new float[batch * F];
        float[] bHidden = new float[batch * H];
        float[] bOut = new float[batch * O];
        float[] dOut = new float[batch * O];
        float[] dHidden = new float[batch * H];
        float[] dPart = new float[batch * F];
        float[] dFeatures = new float[batch * F];
        float[] dMiddle = new float[batch * F];
        float[] hPart = new float[batch * H];
        float[] scratch = new float[32];
        int[][] order = new int[3][];

        long start = System.nanoTime();
        long lastPrint = start;
        long samples = 0;
        double finishAt = -1;
        double surprise = 0;
        int surprises = 0;
        double[] sums = new double[2];
        long clipped = 0;
        long seen = 0;
        for (int iteration = 0; ; iteration++) {
            double spent = (System.nanoTime() - start) / 3.6e12;
            if (finishAt < 0 && (spent > hours || iteration % 10 == 0 && new File(dir, "finish").exists())) {
                finishAt = spent;
                log.println("winding down");
            }
            // While winding down, the steps get smaller and he tries out less
            double down = finishAt < 0 ? 0.0 : (spent - finishAt) / windDown;
            if (down >= 1.0) {
                break;
            }
            float rate = (float) (3.0E-4 * Math.min(1.0, 0.15 + samples / 1.5e6) * (1.0 - 0.9 * down));
            float curiosity = (float) (0.007 * (1.0 - 0.6 * down));
            Brain rivalBrain = old.get(random.nextInt(3) == 0 ? random.nextInt(old.size()) : old.size() - 1);

            for (int t = 0; t < STEPS; t++) {
                int row = t * n;
                together(threads, kinds, kind -> {
                    kind.dojo.observe();
                    System.arraycopy(kind.dojo.view, 0, view, kind.row * S, kind.dojo.rows * S);
                });
                System.arraycopy(view, 0, obs, row * S, n * S);
                think(brain, view, middle, features, hidden, out, n, regionStart, regionRows);
                for (Discipline kind : kinds) {
                    for (int i = 0; i < kind.dojo.rows; i++) {
                        int at = row + kind.row + i;
                        mask[0][at] = kind.dojo.moves[i];
                        mask[1][at] = kind.dojo.jumps[i];
                        mask[2][at] = kind.dojo.hands[i];
                        valid[at] = kind.dojo.active[i];
                        values[at] = valid[at] ? out[(kind.row + i) * O + Policy.VALUE] : 0.0F;
                        if (valid[at]) {
                            Body body = kind.dojo.body(i);
                            Choice c = body.choice;
                            logs[at] = Policy.sample(out, (kind.row + i) * O, mask[0][at], mask[1][at], mask[2][at], 1.0F, random, c);
                            act[0][at] = c.move;
                            act[1][at] = c.jump;
                            act[2][at] = c.hand;
                        }
                    }
                }
                together(threads, kinds, kind -> kind.dojo.observeRivals());
                for (Discipline kind : kinds) {
                    int rivals = kind.dojo.rivalCount;
                    if (rivals > 0) {
                        // The arrays of his own thoughts are free again
                        rivalBrain.cortex.forward(kind.dojo.rivalView, 0, middle, features, 0, rivals);
                        (kind.region == 0 ? rivalBrain.player : rivalBrain.gun).forward(features, 0, hidden, 0, out, 0, rivals);
                        for (int i = 0; i < rivals; i++) {
                            Dojo.Slot slot = kind.dojo.slots[kind.dojo.rivals[i]];
                            Policy.sample(out, i * O, slot.theirs.moves, slot.theirs.jumps, slot.theirs.hands, 1.0F, random, slot.fight.rival.choice);
                        }
                    }
                    if (kind.dojo.perFight == 1 && kind.region < 2) {
                        for (int i = t % 2; i < kind.dojo.slots.length; i += 3) {
                            Dojo.Slot slot = kind.dojo.slots[i];
                            if (!slot.network) {
                                Senses.write(slot.theirs, copyObs, copyAt * S);
                                Choice c = slot.fight.rival.choice;
                                int at = copyAt * 6;
                                copyAct[at] = slot.theirs.moves;
                                copyAct[at + 1] = slot.theirs.jumps;
                                copyAct[at + 2] = slot.theirs.hands;
                                copyAct[at + 3] = c.move;
                                copyAct[at + 4] = c.jump;
                                copyAct[at + 5] = c.hand;
                                copyAt = (copyAt + 1) % memory;
                                copyCount = Math.min(memory, copyCount + 1);
                            }
                        }
                    }
                }
                together(threads, kinds, kind -> kind.dojo.advance(rewards, over, row + kind.row));
            }
            together(threads, kinds, kind -> {
                kind.dojo.observe();
                System.arraycopy(kind.dojo.view, 0, view, kind.row * S, kind.dojo.rows * S);
            });
            think(brain, view, middle, features, hidden, out, n, regionStart, regionRows);
            for (Discipline kind : kinds) {
                for (int i = 0; i < kind.dojo.rows; i++) {
                    values[total + kind.row + i] = kind.dojo.active[i] ? out[(kind.row + i) * O + Policy.VALUE] : 0.0F;
                }
            }
            Returns.compute(rewards, over, values, STEPS, n, advantages, results);
            int used = 0;
            for (int region = 0; region < 3; region++) {
                order[region] = usable(valid, region, regionStart, n);
                used += order[region].length;
                normalize(advantages, order[region]);
            }
            for (int at = 0; at < total; at++) {
                sums[0] += valid[at] ? rewards[at] : 0.0F;
            }
            sums[1] += used;
            samples += used;

            int minis = Math.max(1, Math.round(used / (float) MINI + 0.49F));
            for (int epoch = 0; epoch < EPOCHS; epoch++) {
                for (int[] list : order) {
                    shuffle(list, random);
                }
                for (int mini = 0; mini < minis; mini++) {
                    int[] from = new int[4];
                    int[] size = new int[3];
                    int count = 0;
                    for (int region = 0; region < 3; region++) {
                        size[region] = order[region].length / minis;
                        from[region] = count;
                        for (int i = 0; i < size[region]; i++) {
                            System.arraycopy(obs, order[region][mini * size[region] + i] * S, bObs, count++ * S, S);
                        }
                    }
                    from[3] = count;
                    int[] picks = new int[COPIES];
                    for (int i = 0; i < COPIES; i++) {
                        picks[i] = random.nextInt(copyCount);
                        System.arraycopy(copyObs, picks[i] * S, bObs, (count + i) * S, S);
                    }
                    int all = count + COPIES;
                    brain.cortex.forward(bObs, 0, bMiddle, bFeatures, 0, all);
                    List<Region> regions = brain.regions();
                    for (int region = 0; region < 4; region++) {
                        int rowsHere = region < 3 ? size[region] : COPIES;
                        regions.get(region).forward(bFeatures, from[region] * F, bHidden, from[region] * H, bOut, from[region] * O, rowsHere);
                    }
                    for (int region = 0; region < 3; region++) {
                        for (int i = 0; i < size[region]; i++) {
                            int at = order[region][mini * size[region] + i];
                            int b = from[region] + i;
                            clipped += Policy.learn(bOut, b * O, dOut, b * O, mask[0][at], mask[1][at], mask[2][at], act[0][at], act[1][at], act[2][at],
                                    logs[at], advantages[at], results[at], curiosity, 0.5F, 0.2F, 1.0F / count, scratch) ? 1 : 0;
                            seen++;
                        }
                    }
                    for (int i = 0; i < COPIES; i++) {
                        int at = picks[i] * 6;
                        surprise += Policy.imitate(bOut, (count + i) * O, dOut, (count + i) * O, copyAct[at], copyAct[at + 1], copyAct[at + 2],
                                copyAct[at + 3], copyAct[at + 4], copyAct[at + 5], 0.12F / COPIES, scratch);
                        surprises++;
                    }
                    for (int region = 0; region < 4; region++) {
                        int rowsHere = region < 3 ? size[region] : COPIES;
                        back(regions.get(region), bFeatures, from[region], bHidden, dOut, dHidden, dPart, dFeatures, hPart, rowsHere);
                    }
                    brain.cortex.backward(bObs, 0, bMiddle, bFeatures, dFeatures, dMiddle, all);
                    double norm = 0;
                    for (Layer layer : brain.layers()) {
                        norm += layer.gradientSquared();
                    }
                    float scale = (float) Math.min(1.0, 0.7 / Math.max(1.0E-6, Math.sqrt(norm)));
                    List<Layer> layers = brain.layers();
                    List<Future<?>> steps = new ArrayList<>();
                    for (int part = 0; part < 2; part++) {
                        int first = part;
                        steps.add(threads.submit(() -> {
                            // The second layer of the cortex is about as large as everything else
                            for (int i = 0; i < layers.size(); i++) {
                                if (i == 1 == (first == 0)) {
                                    layers.get(i).step(rate, scale);
                                }
                            }
                        }));
                    }
                    for (Future<?> step : steps) {
                        step.get();
                    }
                }
            }
            if (iteration % 45 == 44) {
                old.add(brain.copy());
                if (old.size() > 7) {
                    old.remove(random.nextInt(old.size() - 3));
                }
            }
            if (System.nanoTime() - lastPrint > 120e9) {
                double minutes = (System.nanoTime() - start) / 6e10;
                StringBuilder line = new StringBuilder(String.format("%6.1f min %6.2f M ", minutes, samples / 1e6));
                for (Discipline kind : kinds) {
                    line.append(" | ").append(kind.result());
                }
                line.append(String.format(" | reward %.4f clipped %.2f copy %.3f", sums[0] / sums[1], clipped / (double) seen, surprise / surprises));
                System.out.println(line);
                log.println(line);
                Arrays.fill(sums, 0);
                clipped = seen = 0;
                surprise = 0;
                surprises = 0;
                lastPrint = System.nanoTime();
                brain.write(save);
            }
        }
        brain.write(save);
        System.out.println("done, " + samples + " decisions");
    }

    private interface Work {
        void on(Discipline kind);
    }

    /** Both processor cores play. Every kind of fight has its own random numbers, so the order does not matter. */
    private static void together(ExecutorService threads, List<Discipline> kinds, Work work) throws Exception {
        List<Future<?>> parts = new ArrayList<>();
        for (Discipline kind : kinds) {
            parts.add(threads.submit(() -> work.on(kind)));
        }
        for (Future<?> part : parts) {
            part.get();
        }
    }

    private static void think(Brain brain, float[] view, float[] middle, float[] features, float[] hidden, float[] out, int n, int[] start, int[] rows) {
        brain.cortex.forward(view, 0, middle, features, 0, n);
        for (int region = 0; region < 3; region++) {
            brain.regions().get(region).forward(features, start[region] * F, hidden, start[region] * H, out, start[region] * O, rows[region]);
        }
    }

    private static void back(Region region, float[] features, int row, float[] hidden, float[] dOut, float[] dHidden,
                             float[] dPart, float[] dFeatures, float[] hPart, int rows) {
        System.arraycopy(hidden, row * H, hPart, 0, rows * H);
        float[] d = new float[rows * O];
        System.arraycopy(dOut, row * O, d, 0, rows * O);
        region.backward(features, row * F, hPart, d, dHidden, dPart, rows);
        System.arraycopy(dPart, 0, dFeatures, row * F, rows * F);
    }

    private static int[] usable(boolean[] valid, int region, int[] start, int n) {
        int[] list = new int[STEPS * (start[region + 1] - start[region])];
        int count = 0;
        for (int t = 0; t < STEPS; t++) {
            for (int i = start[region]; i < start[region + 1]; i++) {
                if (valid[t * n + i]) {
                    list[count++] = t * n + i;
                }
            }
        }
        return Arrays.copyOf(list, count);
    }

    private static void normalize(float[] values, int[] which) {
        double sum = 0;
        double squares = 0;
        for (int i : which) {
            sum += values[i];
            squares += values[i] * (double) values[i];
        }
        double mean = sum / which.length;
        double spread = Math.sqrt(Math.max(1.0E-8, squares / which.length - mean * mean));
        for (int i : which) {
            values[i] = (float) ((values[i] - mean) / spread);
        }
    }

    private static void shuffle(int[] order, Random random) {
        for (int i = order.length - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            int x = order[i];
            order[i] = order[j];
            order[j] = x;
        }
    }
}

package com.projectnemesis.training;

import com.projectnemesis.brain.dream.Dojo;
import com.projectnemesis.brain.dream.Policy;
import com.projectnemesis.brain.dream.Returns;
import com.projectnemesis.brain.dream.Sparring;
import com.projectnemesis.brain.fight.Choice;
import com.projectnemesis.brain.fight.Senses;
import com.projectnemesis.brain.net.Cortex;
import com.projectnemesis.brain.net.Kernel;
import com.projectnemesis.brain.net.Layer;
import com.projectnemesis.brain.net.Region;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Trains the instinct that ships with the mod: the shared cortex, one region for duels with players, one for mobs, and
 * one that knows how an average human fights. Runs once, outside of the game.
 */
public final class Pretrain {
    /** Hours of ever smaller steps at the end. */
    static final double WIND_DOWN = 0.4;
    static final int DUELS = 384;
    static final int MOBS = 256;
    static final int N = DUELS + MOBS;
    static final int STEPS = 32;
    static final int S = Senses.SIZE;
    static final int F = Cortex.WIDTH;
    static final int H = Region.HIDDEN;
    static final int O = Policy.SIZE;

    static final class Brain {
        final Cortex cortex = new Cortex(S);
        final Region player = new Region(F, O);
        final Region mob = new Region(F, O);
        final Region human = new Region(F, O);

        Brain random(Random r) {
            this.cortex.initialize(r);
            this.player.initialize(r);
            this.mob.initialize(r);
            this.human.initialize(r);
            return this;
        }

        List<Layer> layers() {
            return List.of(this.cortex.first, this.cortex.second, this.player.hidden, this.player.output,
                    this.mob.hidden, this.mob.output, this.human.hidden, this.human.output);
        }

        Brain copy() {
            Brain b = new Brain();
            List<Layer> from = this.layers();
            List<Layer> to = b.layers();
            for (int i = 0; i < from.size(); i++) {
                to.get(i).set(from.get(i));
            }
            return b;
        }

        void write(File file) throws IOException {
            File temp = new File(file.getPath() + ".tmp");
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(temp)))) {
                for (Layer layer : this.layers()) {
                    layer.write(out);
                }
            }
            if (!temp.renameTo(file)) {
                throw new IOException("cannot rename " + temp);
            }
        }

        Brain read(File file) throws IOException {
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
                for (Layer layer : this.layers()) {
                    layer.read(in);
                }
            }
            return this;
        }
    }

    public static void main(String[] args) throws Exception {
        String library = args[0];
        File dir = new File(args[1]);
        double hours = Double.parseDouble(args[2]);
        dir.mkdirs();
        Kernel.use(new NativeKernel(library));
        Random random = new Random(20261228L);
        File save = new File(dir, "instinct.bin");
        Brain brain = save.exists() ? new Brain().read(save) : new Brain().random(random);
        List<Brain> old = new ArrayList<>();
        old.add(brain.copy());
        PrintWriter log = new PrintWriter(new FileWriter(new File(dir, "log.txt"), true), true);

        Sparring sparring = new Sparring(random);
        boolean[] selfPlay = {false};
        int[] tally = new int[12];
        double[] sums = new double[4];
        Dojo.Partner partner = (slot, r) -> {
            if (slot.tag == 1) {
                sparring.mobs(slot, r);
            } else {
                sparring.duel(slot, r, selfPlay[0] && r.nextInt(10) < 4);
            }
        };
        // The tag has to be known before the first fight is prepared, so the slots are told once and prepared again
        Dojo dojo = new Dojo(N, random.nextLong(), (slot, r) -> sparring.duel(slot, r, false));
        for (int i = 0; i < N; i++) {
            dojo.slots[i].tag = i < DUELS ? 0 : 1;
        }
        Dojo real = new Dojo(1, 1, (slot, r) -> sparring.duel(slot, r, false));
        java.lang.reflect.Field field = Dojo.class.getDeclaredField("partner");
        field.setAccessible(true);
        field.set(dojo, partner);
        for (int i = 0; i < N; i++) {
            partner.prepare(dojo.slots[i], random);
        }
        dojo.judge(slot -> {
            int kind = slot.tag == 1 ? (slot.fight.mobs[0].traits.boss ? 9 : 6) : slot.network ? 3 : 0;
            tally[kind + (slot.fight.won ? 0 : slot.fight.lost ? 1 : 2)]++;
        });

        int total = STEPS * N;
        float[] obs = new float[total * S];
        int[] moves = new int[total];
        int[] jumps = new int[total];
        int[] hands = new int[total];
        int[] move = new int[total];
        int[] jump = new int[total];
        int[] hand = new int[total];
        float[] logs = new float[total];
        float[] values = new float[total + N];
        float[] rewards = new float[total];
        boolean[] over = new boolean[total];
        float[] advantages = new float[total];
        float[] results = new float[total];

        // Decisions of the imagined humans, for the region that copies them
        int copies = 6144;
        float[] copyObs = new float[copies * S];
        int[] copyAct = new int[copies * 6];

        float[] middle = new float[N * F];
        float[] features = new float[N * F];
        float[] hidden = new float[N * H];
        float[] out = new float[N * O];
        float[] rMiddle = new float[N * F];
        float[] rFeatures = new float[N * F];
        float[] rHidden = new float[N * H];
        float[] rOut = new float[N * O];

        int batchDuel = 2432;
        int batchMob = 1664;
        int batchCopy = 512;
        int batch = batchDuel + batchMob + batchCopy;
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

        int[] duelOrder = new int[STEPS * DUELS];
        int[] mobOrder = new int[STEPS * MOBS];
        for (int t = 0, d = 0, m = 0; t < STEPS; t++) {
            for (int i = 0; i < N; i++) {
                if (i < DUELS) {
                    duelOrder[d++] = t * N + i;
                } else {
                    mobOrder[m++] = t * N + i;
                }
            }
        }

        long start = System.nanoTime();
        long lastPrint = start;
        long samples = 0;
        double finishAt = -1;
        int copyCount = 0;
        int copyAt = 0;
        double surprise = 0;
        int surprises = 0;
        Choice choice = new Choice();
        for (int iteration = 0; ; iteration++) {
            double spent = (System.nanoTime() - start) / 3.6e12;
            if (finishAt < 0 && (spent > hours || iteration % 20 == 0 && new File(dir, "finish").exists())) {
                finishAt = spent;
                log.println("winding down");
            }
            // While winding down, the steps get smaller and he tries out less
            double down = finishAt < 0 ? 0.0 : (spent - finishAt) / WIND_DOWN;
            if (down >= 1.0) {
                break;
            }
            float rate = (float) (3.0E-4 * (1.0 - 0.9 * down));
            float curiosity = (float) (Math.max(0.005, 0.012 - 0.007 * samples / 25.0e6) * (1.0 - 0.7 * down));
            selfPlay[0] = samples > 4_000_000 || save.exists() && args.length > 3;
            Brain rivalBrain = old.get(random.nextInt(3) == 0 ? random.nextInt(old.size()) : old.size() - 1);

            for (int t = 0; t < STEPS; t++) {
                int row = t * N;
                dojo.observe();
                System.arraycopy(dojo.view, 0, obs, row * S, N * S);
                think(brain, dojo.view, middle, features, hidden, out);
                for (int i = 0; i < N; i++) {
                    moves[row + i] = dojo.moves[i];
                    jumps[row + i] = dojo.jumps[i];
                    hands[row + i] = dojo.hands[i];
                    Choice c = dojo.slots[i].fight.me.choice;
                    logs[row + i] = Policy.sample(out, i * O, dojo.moves[i], dojo.jumps[i], dojo.hands[i], 1.0F, random, c);
                    values[row + i] = out[i * O + Policy.VALUE];
                    move[row + i] = c.move;
                    jump[row + i] = c.jump;
                    hand[row + i] = c.hand;
                }
                dojo.observeRivals();
                if (dojo.rivalCount > 0) {
                    int n = dojo.rivalCount;
                    rivalBrain.cortex.forward(dojo.rivalView, 0, rMiddle, rFeatures, 0, n);
                    rivalBrain.player.forward(rFeatures, 0, rHidden, 0, rOut, 0, n);
                    for (int i = 0; i < n; i++) {
                        Dojo.Slot slot = dojo.slots[dojo.rivals[i]];
                        Policy.sample(rOut, i * O, slot.theirs.moves, slot.theirs.jumps, slot.theirs.hands, 1.0F, random, slot.fight.rival.choice);
                    }
                }
                for (int i = t % 2; i < DUELS; i += 3) {
                    Dojo.Slot slot = dojo.slots[i];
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
                        copyAt = (copyAt + 1) % copies;
                        copyCount = Math.min(copies, copyCount + 1);
                    }
                }
                dojo.advance(rewards, over, row);
            }
            dojo.observe();
            think(brain, dojo.view, middle, features, hidden, out);
            for (int i = 0; i < N; i++) {
                values[total + i] = out[i * O + Policy.VALUE];
            }
            Returns.compute(rewards, over, values, STEPS, N, advantages, results);
            double rewardSum = 0;
            for (float r : rewards) {
                rewardSum += r;
            }
            sums[0] += rewardSum / total;
            sums[1]++;
            samples += total;
            normalize(advantages, duelOrder);
            normalize(advantages, mobOrder);

            int clipped = 0;
            int seen = 0;
            for (int epoch = 0; epoch < 3; epoch++) {
                shuffle(duelOrder, random);
                shuffle(mobOrder, random);
                int minis = Math.min(duelOrder.length / batchDuel, mobOrder.length / batchMob);
                for (int mini = 0; mini < minis; mini++) {
                    for (int i = 0; i < batchDuel; i++) {
                        System.arraycopy(obs, duelOrder[mini * batchDuel + i] * S, bObs, i * S, S);
                    }
                    for (int i = 0; i < batchMob; i++) {
                        System.arraycopy(obs, mobOrder[mini * batchMob + i] * S, bObs, (batchDuel + i) * S, S);
                    }
                    int[] picks = new int[batchCopy];
                    for (int i = 0; i < batchCopy; i++) {
                        picks[i] = random.nextInt(Math.max(1, copyCount));
                        System.arraycopy(copyObs, picks[i] * S, bObs, (batchDuel + batchMob + i) * S, S);
                    }
                    brain.cortex.forward(bObs, 0, bMiddle, bFeatures, 0, batch);
                    brain.player.forward(bFeatures, 0, bHidden, 0, bOut, 0, batchDuel);
                    brain.mob.forward(bFeatures, batchDuel * F, bHidden, batchDuel * H, bOut, batchDuel * O, batchMob);
                    int copyRow = batchDuel + batchMob;
                    brain.human.forward(bFeatures, copyRow * F, bHidden, copyRow * H, bOut, copyRow * O, batchCopy);
                    for (int i = 0; i < copyRow; i++) {
                        int at = i < batchDuel ? duelOrder[mini * batchDuel + i] : mobOrder[mini * batchMob + i - batchDuel];
                        if (Policy.learn(bOut, i * O, dOut, i * O, moves[at], jumps[at], hands[at], move[at], jump[at], hand[at], logs[at],
                                advantages[at], results[at], curiosity, 0.5F, 0.2F, 1.0F / copyRow, scratch)) {
                            clipped++;
                        }
                        seen++;
                    }
                    for (int i = 0; i < batchCopy; i++) {
                        int at = picks[i] * 6;
                        surprise += Policy.imitate(bOut, (copyRow + i) * O, dOut, (copyRow + i) * O, copyAct[at], copyAct[at + 1], copyAct[at + 2],
                                copyAct[at + 3], copyAct[at + 4], copyAct[at + 5], 0.15F / batchCopy, scratch);
                        surprises++;
                    }
                    back(brain.player, bFeatures, 0, bHidden, bOut, dOut, dHidden, dPart, dFeatures, hPart, batchDuel);
                    back(brain.mob, bFeatures, batchDuel, bHidden, bOut, dOut, dHidden, dPart, dFeatures, hPart, batchMob);
                    back(brain.human, bFeatures, copyRow, bHidden, bOut, dOut, dHidden, dPart, dFeatures, hPart, batchCopy);
                    brain.cortex.backward(bObs, 0, bMiddle, bFeatures, dFeatures, dMiddle, batch);
                    double norm = 0;
                    for (Layer layer : brain.layers()) {
                        norm += layer.gradientSquared();
                    }
                    norm = Math.sqrt(norm);
                    float scale = (float) Math.min(1.0, 0.7 / Math.max(1.0E-6, norm));
                    for (Layer layer : brain.layers()) {
                        layer.step(rate, scale);
                    }
                }
            }
            if (iteration % 60 == 59) {
                old.add(brain.copy());
                if (old.size() > 8) {
                    old.remove(random.nextInt(old.size() - 3));
                }
            }
            if (System.nanoTime() - lastPrint > 60e9) {
                double minutes = (System.nanoTime() - start) / 6e10;
                String line = String.format("%6.1f min  %6.2f M decisions  humans %s  himself %s  mobs %s  bosses %s  reward %.4f  clipped %.2f  copy %.3f",
                        minutes, samples / 1e6, share(tally, 0), share(tally, 3), share(tally, 6), share(tally, 9), sums[0] / sums[1], clipped / (double) seen, surprise / surprises);
                System.out.println(line);
                log.println(line);
                java.util.Arrays.fill(tally, 0);
                sums[0] = sums[1] = 0;
                surprise = 0;
                surprises = 0;
                lastPrint = System.nanoTime();
                brain.write(save);
            }
        }
        brain.write(save);
        System.out.println("done, " + samples + " decisions");
    }

    private static void think(Brain brain, float[] view, float[] middle, float[] features, float[] hidden, float[] out) {
        brain.cortex.forward(view, 0, middle, features, 0, N);
        brain.player.forward(features, 0, hidden, 0, out, 0, DUELS);
        brain.mob.forward(features, DUELS * F, hidden, DUELS * H, out, DUELS * O, MOBS);
    }

    private static void back(Region region, float[] features, int row, float[] hidden, float[] out, float[] dOut, float[] dHidden,
                             float[] dPart, float[] dFeatures, float[] hPart, int rows) {
        System.arraycopy(hidden, row * H, hPart, 0, rows * H);
        float[] d = new float[rows * O];
        System.arraycopy(dOut, row * O, d, 0, rows * O);
        region.backward(features, row * F, hPart, d, dHidden, dPart, rows);
        System.arraycopy(dPart, 0, dFeatures, row * F, rows * F);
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

    private static String share(int[] tally, int at) {
        int sum = Math.max(1, tally[at] + tally[at + 1] + tally[at + 2]);
        return String.format("%2d/%2d", tally[at] * 100 / sum, tally[at + 1] * 100 / sum);
    }
}

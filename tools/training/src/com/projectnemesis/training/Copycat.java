package com.projectnemesis.training;

import com.projectnemesis.brain.dream.Dojo;
import com.projectnemesis.brain.dream.Policy;
import com.projectnemesis.brain.dream.Sparring;
import com.projectnemesis.brain.fight.Senses;
import com.projectnemesis.brain.net.Cortex;
import com.projectnemesis.brain.net.Kernel;
import com.projectnemesis.brain.net.Region;

import java.io.File;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Random;

/**
 * The last step of the training. The region of the average human learns to predict players from what can be seen of them
 * from the outside, exactly the way they are recorded in the game, with swords, bows and guns. Every copy of a real player
 * starts from here.
 */
public final class Copycat {
    /** Fights without and with guns, half of each. */
    private static final int HALF = 256;
    private static final int FIGHTS = HALF * 2;
    private static final int BATCH = 1024;
    private static final int POOL = 48;

    public static void main(String[] args) throws Exception {
        Kernel.use(new NativeKernel(args[0]));
        Brain brain = new Brain().read(new File(args[1]));
        File target = new File(args[2]);
        double minutes = Double.parseDouble(args[3]);
        int s = Senses.SIZE;
        int f = Cortex.WIDTH;
        int h = Region.HIDDEN;
        int o = Policy.SIZE;
        Random random = new Random(77);
        Sparring sparring = new Sparring(random);
        // The seen action is cleared when a fight ends, so it has to be picked up in between
        Map<Dojo.Slot, int[]> last = new IdentityHashMap<>();
        Dojo[] dojos = {new Dojo(HALF, 5, (slot, r) -> sparring.duel(slot, r, false)), new Dojo(HALF, 6, (slot, r) -> sparring.guns(slot, r, false))};
        for (Dojo dojo : dojos) {
            dojo.judge(slot -> last.put(slot, new int[]{slot.seen.move, slot.seen.jump, slot.seen.hand}));
        }

        // Moments of the last POOL steps, so neighbors in time do not end up in the same batch
        int size = POOL * FIGHTS;
        float[] features = new float[size * f];
        int[][] act = new int[6][size];
        float[] view = new float[FIGHTS * s];
        float[] middle = new float[FIGHTS * f];
        float[] mine = new float[FIGHTS * f];
        float[] hidden = new float[Math.max(FIGHTS, BATCH) * h];
        float[] out = new float[Math.max(FIGHTS, BATCH) * o];
        float[] batch = new float[BATCH * f];
        float[] dOut = new float[BATCH * o];
        float[] dHidden = new float[BATCH * h];
        float[] scratch = new float[32];
        float[] rewards = new float[HALF];
        boolean[] over = new boolean[HALF];
        Region region = brain.human;
        long start = System.nanoTime();
        int step = 0;
        double surprise = 0;
        double[] guessed = new double[2];
        long[] seen = new long[2];
        while (true) {
            double done = (System.nanoTime() - start) / 6.0e10 / minutes;
            if (done >= 1.0) {
                break;
            }
            int row = step % POOL * FIGHTS;
            for (int d = 0; d < 2; d++) {
                Dojo dojo = dojos[d];
                dojo.observe();
                brain.cortex.forward(dojo.view, 0, middle, mine, 0, HALF);
                (d == 0 ? brain.player : brain.gun).forward(mine, 0, hidden, 0, out, 0, HALF);
                for (int i = 0; i < HALF; i++) {
                    Policy.sample(out, i * o, dojo.moves[i], dojo.jumps[i], dojo.hands[i], 1.2F, random, dojo.slots[i].fight.me.choice);
                }
                dojo.observeRivals();
                for (int i = 0; i < HALF; i++) {
                    Dojo.Slot slot = dojo.slots[i];
                    int at = d * HALF + i;
                    Dojo.asSeen(slot.theirs, slot.seen);
                    Senses.write(slot.theirs, view, at * s);
                    act[0][row + at] = slot.theirs.moves;
                    act[1][row + at] = slot.theirs.jumps;
                    act[2][row + at] = slot.theirs.hands;
                }
            }
            brain.cortex.forward(view, 0, middle, features, row * f, FIGHTS);
            for (int d = 0; d < 2; d++) {
                Dojo dojo = dojos[d];
                last.clear();
                dojo.advance(rewards, over, 0);
                for (int i = 0; i < HALF; i++) {
                    Dojo.Slot slot = dojo.slots[i];
                    int[] did = over[i] && last.containsKey(slot) ? last.get(slot) : new int[]{slot.seen.move, slot.seen.jump, slot.seen.hand};
                    for (int part = 0; part < 3; part++) {
                        act[3 + part][row + d * HALF + i] = did[part];
                    }
                }
            }
            step++;
            if (step < POOL) {
                continue;
            }
            float rate = (float) (4.0E-4 * (1.0 - 0.95 * done));
            for (int mini = 0; mini < 2; mini++) {
                int[] picks = new int[BATCH];
                for (int i = 0; i < BATCH; i++) {
                    picks[i] = random.nextInt(size);
                    System.arraycopy(features, picks[i] * f, batch, i * f, f);
                }
                region.forward(batch, 0, hidden, 0, out, 0, BATCH);
                for (int i = 0; i < BATCH; i++) {
                    int at = picks[i];
                    int kind = at % FIGHTS / HALF;
                    surprise += Policy.imitate(out, i * o, dOut, i * o, act[0][at], act[1][at], act[2][at], act[3][at], act[4][at], act[5][at], 1.0F / BATCH, scratch);
                    guessed[kind] += Policy.guessed(out, i * o, act[0][at], act[2][at], act[3][at], act[5][at]);
                    seen[kind]++;
                }
                region.backward(batch, 0, hidden, dOut, dHidden, null, BATCH);
                double norm = Math.sqrt(region.hidden.gradientSquared() + region.output.gradientSquared());
                float scale = (float) Math.min(1.0, 1.0 / Math.max(1.0E-6, norm));
                region.hidden.step(rate, scale);
                region.output.step(rate, scale);
            }
            if (step % 500 == 0) {
                System.out.printf("%5.1f %%  %,d moments  surprise %.3f  guessed %.1f %% with swords, %.1f %% with guns%n", done * 100, (long) step * FIGHTS,
                        surprise / (seen[0] + seen[1]), guessed[0] / seen[0] * 100, guessed[1] / seen[1] * 100);
                surprise = 0;
                java.util.Arrays.fill(guessed, 0);
                java.util.Arrays.fill(seen, 0);
            }
        }
        brain.write(target);
    }
}

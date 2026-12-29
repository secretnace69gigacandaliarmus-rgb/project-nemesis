package com.projectnemesis.training;

import com.projectnemesis.brain.dream.Dojo;
import com.projectnemesis.brain.dream.Policy;
import com.projectnemesis.brain.dream.Sparring;
import com.projectnemesis.brain.fight.Senses;
import com.projectnemesis.brain.net.Cortex;
import com.projectnemesis.brain.net.Kernel;
import com.projectnemesis.brain.net.Region;

import java.io.File;
import java.util.Random;

/**
 * The last step of the training. The region of the average human learns to predict players from what can be seen of them
 * from the outside, exactly the way they are recorded in the game. Every copy of a real player starts from here.
 */
public final class Copycat {
    private static final int FIGHTS = 512;
    private static final int BATCH = 1024;
    private static final int POOL = 48;

    public static void main(String[] args) throws Exception {
        Kernel.use(new NativeKernel(args[0]));
        Pretrain.Brain brain = new Pretrain.Brain().read(new File(args[1]));
        File target = new File(args[2]);
        double minutes = Double.parseDouble(args[3]);
        int s = Senses.SIZE;
        int f = Cortex.WIDTH;
        int h = Region.HIDDEN;
        int o = Policy.SIZE;
        Random random = new Random(77);
        Sparring sparring = new Sparring(random);
        Dojo dojo = new Dojo(FIGHTS, 5, (slot, r) -> sparring.duel(slot, r, false));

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
        Region region = brain.human;
        long start = System.nanoTime();
        int step = 0;
        double surprise = 0;
        double guessed = 0;
        long seen = 0;
        while (true) {
            double done = (System.nanoTime() - start) / 6.0e10 / minutes;
            if (done >= 1.0) {
                break;
            }
            int row = step % POOL * FIGHTS;
            dojo.observe();
            brain.cortex.forward(dojo.view, 0, middle, mine, 0, FIGHTS);
            brain.player.forward(mine, 0, hidden, 0, out, 0, FIGHTS);
            for (int i = 0; i < FIGHTS; i++) {
                Policy.sample(out, i * o, dojo.moves[i], dojo.jumps[i], dojo.hands[i], 1.2F, random, dojo.slots[i].fight.me.choice);
            }
            dojo.observeRivals();
            for (int i = 0; i < FIGHTS; i++) {
                Dojo.Slot slot = dojo.slots[i];
                Dojo.asSeen(slot.theirs, slot.seen);
                Senses.write(slot.theirs, view, i * s);
                act[0][row + i] = slot.theirs.moves;
                act[1][row + i] = slot.theirs.jumps;
                act[2][row + i] = slot.theirs.hands;
            }
            brain.cortex.forward(view, 0, middle, features, row * f, FIGHTS);
            float[] rewards = new float[FIGHTS];
            boolean[] over = new boolean[FIGHTS];
            // The seen action is cleared when a fight ends, so it has to be picked up in between
            int[][] did = new int[3][FIGHTS];
            dojo.judge(slot -> {
                for (int i = 0; i < FIGHTS; i++) {
                    if (dojo.slots[i] == slot) {
                        did[0][i] = slot.seen.move;
                        did[1][i] = slot.seen.jump;
                        did[2][i] = slot.seen.hand;
                    }
                }
            });
            dojo.advance(rewards, over, 0);
            for (int i = 0; i < FIGHTS; i++) {
                Dojo.Slot slot = dojo.slots[i];
                act[3][row + i] = over[i] ? did[0][i] : slot.seen.move;
                act[4][row + i] = over[i] ? did[1][i] : slot.seen.jump;
                act[5][row + i] = over[i] ? did[2][i] : slot.seen.hand;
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
                    surprise += Policy.imitate(out, i * o, dOut, i * o, act[0][at], act[1][at], act[2][at], act[3][at], act[4][at], act[5][at], 1.0F / BATCH, scratch);
                    guessed += Policy.guessed(out, i * o, act[0][at], act[2][at], act[3][at], act[5][at]);
                    seen++;
                }
                region.backward(batch, 0, hidden, dOut, dHidden, null, BATCH);
                double norm = Math.sqrt(region.hidden.gradientSquared() + region.output.gradientSquared());
                float scale = (float) Math.min(1.0, 1.0 / Math.max(1.0E-6, norm));
                region.hidden.step(rate, scale);
                region.output.step(rate, scale);
            }
            if (step % 500 == 0) {
                System.out.printf("%5.1f %%  %,d moments  surprise %.3f  guessed %.1f %%%n", done * 100, (long) step * FIGHTS, surprise / seen, guessed / seen * 100);
                surprise = guessed = 0;
                seen = 0;
            }
        }
        brain.write(target);
    }
}

package com.projectnemesis.training;

import com.projectnemesis.brain.dream.Dojo;
import com.projectnemesis.brain.dream.Policy;
import com.projectnemesis.brain.dream.Sparring;
import com.projectnemesis.brain.fight.Body;
import com.projectnemesis.brain.fight.Choice;
import com.projectnemesis.brain.fight.Hand;
import com.projectnemesis.brain.fight.Kit;
import com.projectnemesis.brain.fight.Move;
import com.projectnemesis.brain.fight.Senses;
import com.projectnemesis.brain.net.Cortex;
import com.projectnemesis.brain.net.Kernel;
import com.projectnemesis.brain.net.Region;

import java.io.File;
import java.util.Random;

/**
 * How well a brain fights in every kind of fight, against scripted humans, mobs, itself or another brain. With one more word at
 * the end it also shows what he does there: {@code Exam <library> <brain> [rival brain] [fights] [actions]}
 */
public final class Exam {
    private static final int S = Senses.SIZE;
    private static final int F = Cortex.WIDTH;
    private static final int H = Region.HIDDEN;
    private static final int O = Policy.SIZE;
    private static final String[] MOVES = {"stand", "fwd", "SPRINT", "fwd-l", "SPR-L", "fwd-r", "SPR-R", "left", "right", "back-l", "back", "back-r", "FLEE", "COVER"};
    private static final String[] HANDS = {"nothing", "strike", "axe", "shield", "draw/aim", "shoot", "heal", "hip", "reload"};

    static final class Result {
        int won;
        int lost;
        int open;
        double seconds;
        double dealt;
        double taken;
        double hits;
        double fired;
        double distance;
        long steps;
        final long[] moves = new long[Move.COUNT];
        final long[] hands = new long[Hand.COUNT];

        float score() {
            return (this.won + this.open * 0.5F) / Math.max(1, this.won + this.lost + this.open);
        }

        @Override
        public String toString() {
            int n = Math.max(1, this.won + this.lost + this.open);
            return String.format("%5.1f%% won %5.1f%% lost %5.1f%% open, %4.1f s, dealt %5.1f taken %5.1f, hits %.1f shots %.1f, distance %.1f",
                    this.won * 100.0 / n, this.lost * 100.0 / n, this.open * 100.0 / n, this.seconds / n, this.dealt / n, this.taken / n,
                    this.hits / n, this.fired / n, this.distance / this.steps);
        }

        String actions() {
            StringBuilder b = new StringBuilder("      ");
            for (int i = 0; i < MOVES.length; i++) {
                b.append(String.format("%s %.0f ", MOVES[i], this.moves[i] * 100.0 / this.steps));
            }
            b.append("| ");
            for (int i = 0; i < HANDS.length; i++) {
                b.append(String.format("%s %.0f ", HANDS[i], this.hands[i] * 100.0 / this.steps));
            }
            return b.toString();
        }
    }

    /** @param his moves the opponents that are not scripted, null if there are none */
    static Result fight(Cortex cortex, Region region, Cortex hisCortex, Region his, Dojo.Partner partner, int perFight, int fights, long seed, float calm) {
        int size = 96;
        Result r = new Result();
        Random random = new Random(seed);
        Dojo dojo = new Dojo(size, perFight, seed, partner);
        dojo.judge(slot -> {
            if (slot.fight.won) {
                r.won++;
            } else if (slot.fight.lost) {
                r.lost++;
            } else {
                r.open++;
            }
            r.seconds += slot.fight.time / 20.0;
            r.dealt += slot.fight.dealt;
            r.taken += slot.fight.taken;
            r.hits += slot.fight.me.hits;
            r.fired += slot.fight.me.fired;
        });
        int n = dojo.rows;
        float[] middle = new float[n * F];
        float[] features = new float[n * F];
        float[] hidden = new float[n * H];
        float[] out = new float[n * O];
        float[] rewards = new float[n];
        boolean[] over = new boolean[n];
        while (r.won + r.lost + r.open < fights) {
            dojo.observe();
            cortex.forward(dojo.view, 0, middle, features, 0, n);
            region.forward(features, 0, hidden, 0, out, 0, n);
            for (int i = 0; i < n; i++) {
                if (!dojo.active[i]) {
                    continue;
                }
                Body body = dojo.body(i);
                Choice c = body.choice;
                Policy.sample(out, i * O, dojo.moves[i], dojo.jumps[i], dojo.hands[i], calm, random, c);
                r.steps++;
                r.moves[c.move]++;
                r.hands[c.hand]++;
                r.distance += Math.min(60, dojo.slots[i / perFight].views[i % perFight].distance);
            }
            dojo.observeRivals();
            if (dojo.rivalCount > 0) {
                int m = dojo.rivalCount;
                hisCortex.forward(dojo.rivalView, 0, middle, features, 0, m);
                his.forward(features, 0, hidden, 0, out, 0, m);
                for (int i = 0; i < m; i++) {
                    Dojo.Slot s = dojo.slots[dojo.rivals[i]];
                    Policy.sample(out, i * O, s.theirs.moves, s.theirs.jumps, s.theirs.hands, calm, random, s.fight.rival.choice);
                }
            }
            dojo.advance(rewards, over, 0);
        }
        return r;
    }

    public static void main(String[] a) throws Exception {
        Kernel.use(new NativeKernel(a[0]));
        Brain brain = new Brain().read(new File(a[1]));
        Brain rival = new Brain().read(new File(a.length > 2 ? a[2] : a[1]));
        int fights = a.length > 3 ? Integer.parseInt(a[3]) : 1000;
        boolean actions = a.length > 4;
        Sparring sparring = new Sparring(new Random(77));
        show("duel, humans", fight(brain.cortex, brain.player, null, null, (s, r) -> sparring.duel(s, r, false), 1, fights, 5, 1), actions);
        show("duel, other brain", fight(brain.cortex, brain.player, rival.cortex, rival.player, (s, r) -> sparring.duel(s, r, true), 1, fights, 5, 1), actions);
        show("guns, humans", fight(brain.cortex, brain.gun, null, null, (s, r) -> sparring.guns(s, r, false), 1, fights, 5, 1), actions);
        show("guns, other brain", fight(brain.cortex, brain.gun, rival.cortex, rival.gun, (s, r) -> sparring.guns(s, r, true), 1, fights, 5, 1), actions);
        show("mobs", fight(brain.cortex, brain.mob, null, null, sparring::mobs, 1, fights, 5, 1), actions);
        show("together", fight(brain.cortex, brain.mob, null, null, sparring::together, 4, fights / 2, 5, 1), actions);
        show("battle", fight(brain.cortex, brain.player, null, null, (s, r) -> sparring.battle(s, r, false), 6, fights / 2, 5, 1), actions);
        show("equals, shields", fight(brain.cortex, brain.player, rival.cortex, rival.player, (s, r) -> {
            sparring.duel(s, r, true);
            for (Body body : new Body[]{s.fight.me, s.fight.rival}) {
                body.kit.set(new Kit());
                body.kit.swordDamage = 6.0F;
                body.kit.swordSpeed = 1.6F;
                body.kit.armor = 15.0F;
                body.kit.shield = true;
                body.state.health = body.state.maxHealth;
            }
        }, 1, fights, 5, 1), actions);
        show("gun battle", fight(brain.cortex, brain.gun, null, null, (s, r) -> sparring.battle(s, r, true), 6, fights / 2, 5, 1), actions);
    }

    private static void show(String name, Result r, boolean actions) {
        System.out.printf("%-18s %s%n", name, r);
        if (actions) {
            System.out.println(r.actions());
        }
    }
}

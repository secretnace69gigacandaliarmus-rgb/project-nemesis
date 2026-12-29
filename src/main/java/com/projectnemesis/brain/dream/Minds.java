package com.projectnemesis.brain.dream;

import com.projectnemesis.brain.net.Cortex;
import com.projectnemesis.brain.net.Region;

import java.util.Random;

/** Decides for the opponents in imagined fights that are moved by a network: copies of real players, and masters. */
final class Minds {
    private final Cortex cortex;
    /** Null as long as he has not watched the real one. */
    private final Region copy;
    private final Region master;
    private final Random random;
    private final float[] middle;
    private final float[] features;
    private final float[] hidden;
    private final float[] out;

    Minds(Cortex cortex, Region copy, Region master, int fights, Random random) {
        this.cortex = cortex;
        this.copy = copy;
        this.master = master;
        this.random = random;
        this.middle = new float[fights * Cortex.WIDTH];
        this.features = new float[fights * Cortex.WIDTH];
        this.hidden = new float[fights * Region.HIDDEN];
        this.out = new float[fights * Policy.SIZE];
    }

    /** What the opponents see has to be in the dojo already. */
    void move(Dojo dojo) {
        if (dojo.rivalCount == 0) {
            return;
        }
        this.cortex.forward(dojo.rivalView, 0, this.middle, this.features, 0, dojo.rivalCount);
        this.move(dojo, this.copy, true);
        this.move(dojo, this.master, false);
    }

    private void move(Dojo dojo, Region mind, boolean copied) {
        if (mind == null) {
            return;
        }
        mind.forward(this.features, 0, this.hidden, 0, this.out, 0, dojo.rivalCount);
        for (int i = 0; i < dojo.rivalCount; i++) {
            Dojo.Slot slot = dojo.slots[dojo.rivals[i]];
            if (slot.copied == copied) {
                Policy.sample(this.out, i * Policy.SIZE, slot.theirs.moves, slot.theirs.jumps, slot.theirs.hands, 1.0F, this.random, slot.fight.rival.choice);
            }
        }
    }
}

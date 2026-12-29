package com.projectnemesis.brain.net;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.Random;

/**
 * The part of the brain that belongs to one opponent. It reads what the shared cortex has recognized and turns it into
 * decisions. Every opponent gets a region of his own, so learning to beat a zombie never spoils what was learned about a player.
 */
public final class Region {
    public static final int HIDDEN = 512;

    public final Layer hidden;
    public final Layer output;

    public Region(int inputs, int outputs) {
        this.hidden = new Layer(inputs, HIDDEN);
        this.output = new Layer(HIDDEN, outputs);
    }

    public Region initialize(Random random) {
        this.hidden.initialize(random, Math.sqrt(2.0));
        // Small first outputs mean that in the beginning every option is about equally likely
        this.output.initialize(random, 0.1);
        return this;
    }

    public Region copy() {
        Region copy = new Region(this.hidden.in, this.output.out);
        copy.set(this);
        return copy;
    }

    public void set(Region other) {
        this.hidden.set(other.hidden);
        this.output.set(other.output);
    }

    /** Moves a little towards another region, so that in the end it is the average of what the other one has been. */
    public void follow(Region other, float share) {
        this.hidden.follow(other.hidden, share);
        this.output.follow(other.output, share);
    }

    public int size() {
        return this.hidden.size() + this.output.size();
    }

    public void forward(float[] features, int featureOffset, float[] hiddenOut, int hiddenOffset, float[] out, int outOffset, int rows) {
        this.hidden.forward(features, featureOffset, hiddenOut, hiddenOffset, rows, true);
        this.output.forward(hiddenOut, hiddenOffset, out, outOffset, rows, false);
    }

    /** Backpropagation for a whole batch. {@code dFeatures} may be null if the cortex does not learn. */
    public void backward(float[] features, int featureOffset, float[] hiddenOut, float[] dOut, float[] dHidden, float[] dFeatures, int rows) {
        this.output.backward(hiddenOut, 0, dOut, dHidden, rows);
        for (int i = 0; i < rows * HIDDEN; i++) {
            if (hiddenOut[i] <= 0.0F) {
                dHidden[i] = 0.0F;
            }
        }
        this.hidden.backward(features, featureOffset, dHidden, dFeatures, rows);
    }

    public void write(DataOutput output) throws IOException {
        this.hidden.write(output);
        this.output.write(output);
    }

    public void read(DataInput input) throws IOException {
        this.hidden.read(input);
        this.output.read(input);
    }
}

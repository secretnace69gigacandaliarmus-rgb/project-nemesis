package com.projectnemesis.brain.net;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.Random;

/** The shared part of the brain. It turns the senses into features that every region understands. */
public final class Cortex {
    public static final int WIDTH = 1536;

    public final Layer first;
    public final Layer second;

    public Cortex(int inputs) {
        this.first = new Layer(inputs, WIDTH);
        this.second = new Layer(WIDTH, WIDTH);
    }

    public Cortex initialize(Random random) {
        this.first.initialize(random, Math.sqrt(2.0));
        this.second.initialize(random, Math.sqrt(2.0));
        return this;
    }

    public int size() {
        return this.first.size() + this.second.size();
    }

    public void forward(float[] x, int xOffset, float[] middle, float[] features, int featureOffset, int rows) {
        this.first.forward(x, xOffset, middle, 0, rows, true);
        this.second.forward(middle, 0, features, featureOffset, rows, true);
    }

    public void backward(float[] x, int xOffset, float[] middle, float[] features, float[] dFeatures, float[] dMiddle, int rows) {
        for (int i = 0; i < rows * WIDTH; i++) {
            if (features[i] <= 0.0F) {
                dFeatures[i] = 0.0F;
            }
        }
        this.second.backward(middle, 0, dFeatures, dMiddle, rows);
        for (int i = 0; i < rows * WIDTH; i++) {
            if (middle[i] <= 0.0F) {
                dMiddle[i] = 0.0F;
            }
        }
        this.first.backward(x, xOffset, dMiddle, null, rows);
    }

    public void write(DataOutput output) throws IOException {
        this.first.write(output);
        this.second.write(output);
    }

    public void read(DataInput input) throws IOException {
        this.first.read(input);
        this.second.read(input);
    }
}

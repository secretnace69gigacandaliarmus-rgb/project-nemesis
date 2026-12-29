package com.projectnemesis.brain.net;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.Random;

/** One fully connected layer with its optimizer (Adam). The memory for learning is only created when it learns. */
public final class Layer {
    private static final float BETA1 = 0.9F;
    private static final float BETA2 = 0.999F;

    public final int in;
    public final int out;
    public final float[] weights;
    public final float[] bias;

    private float[] weightGrad;
    private float[] biasGrad;
    private float[] weightMean;
    private float[] weightVar;
    private float[] biasMean;
    private float[] biasVar;
    private int steps;

    public Layer(int in, int out) {
        this.in = in;
        this.out = out;
        this.weights = new float[in * out];
        this.bias = new float[out];
    }

    public Layer initialize(Random random, double gain) {
        double scale = gain / Math.sqrt(this.in);
        for (int i = 0; i < this.weights.length; i++) {
            this.weights[i] = (float) (random.nextGaussian() * scale);
        }
        return this;
    }

    public Layer copy() {
        Layer copy = new Layer(this.in, this.out);
        copy.set(this);
        return copy;
    }

    public void set(Layer other) {
        System.arraycopy(other.weights, 0, this.weights, 0, this.weights.length);
        System.arraycopy(other.bias, 0, this.bias, 0, this.bias.length);
    }

    /** Moves a little towards another layer. */
    public void follow(Layer other, float share) {
        follow(this.weights, other.weights, share);
        follow(this.bias, other.bias, share);
    }

    private static void follow(float[] mine, float[] theirs, float share) {
        for (int i = 0; i < mine.length; i++) {
            mine[i] += (theirs[i] - mine[i]) * share;
        }
    }

    public int size() {
        return this.weights.length + this.bias.length;
    }

    public void forward(float[] x, int xOffset, float[] y, int yOffset, int rows, boolean relu) {
        Kernel.get().forward(x, xOffset, this.weights, y, yOffset, rows, this.in, this.out);
        for (int i = 0; i < rows; i++) {
            int offset = yOffset + i * this.out;
            for (int c = 0; c < this.out; c++) {
                float v = y[offset + c] + this.bias[c];
                y[offset + c] = relu && v < 0.0F ? 0.0F : v;
            }
        }
    }

    /** Collects gradients. {@code dx} may be null if the layer below does not learn. */
    public void backward(float[] x, int xOffset, float[] dy, float[] dx, int rows) {
        if (this.weightGrad == null) {
            this.weightGrad = new float[this.weights.length];
            this.biasGrad = new float[this.bias.length];
        }
        Kernel.get().gradient(x, xOffset, dy, this.weightGrad, rows, this.in, this.out);
        for (int i = 0; i < rows; i++) {
            for (int c = 0; c < this.out; c++) {
                this.biasGrad[c] += dy[i * this.out + c];
            }
        }
        if (dx != null) {
            Kernel.get().backward(dy, this.weights, dx, rows, this.in, this.out);
        }
    }

    public double gradientSquared() {
        double sum = 0.0;
        if (this.weightGrad != null) {
            for (float g : this.weightGrad) {
                sum += g * g;
            }
            for (float g : this.biasGrad) {
                sum += g * g;
            }
        }
        return sum;
    }

    /** One step of Adam, then the gradients are cleared. */
    public void step(float rate, float gradientScale) {
        if (this.weightGrad == null) {
            return;
        }
        if (this.weightMean == null) {
            this.weightMean = new float[this.weights.length];
            this.weightVar = new float[this.weights.length];
            this.biasMean = new float[this.bias.length];
            this.biasVar = new float[this.bias.length];
        }
        this.steps++;
        float correction1 = (float) (1.0 - Math.pow(BETA1, this.steps));
        float correction2 = (float) (1.0 - Math.pow(BETA2, this.steps));
        adam(this.weights, this.weightGrad, this.weightMean, this.weightVar, rate / correction1, correction2, gradientScale);
        adam(this.bias, this.biasGrad, this.biasMean, this.biasVar, rate / correction1, correction2, gradientScale);
    }

    private static void adam(float[] w, float[] g, float[] mean, float[] var, float rate, float correction2, float scale) {
        for (int i = 0; i < w.length; i++) {
            float grad = g[i] * scale;
            mean[i] = BETA1 * mean[i] + (1.0F - BETA1) * grad;
            var[i] = BETA2 * var[i] + (1.0F - BETA2) * grad * grad;
            w[i] -= rate * mean[i] / ((float) Math.sqrt(var[i] / correction2) + 1.0E-5F);
            g[i] = 0.0F;
        }
    }

    // ------------------------------------------------------------------ Storage, two bytes per value

    public void write(DataOutput output) throws IOException {
        writeHalf(output, this.weights);
        writeHalf(output, this.bias);
    }

    public void read(DataInput input) throws IOException {
        readHalf(input, this.weights);
        readHalf(input, this.bias);
    }

    private static void writeHalf(DataOutput output, float[] values) throws IOException {
        byte[] bytes = new byte[values.length * 2];
        for (int i = 0; i < values.length; i++) {
            short half = Half.fromFloat(values[i]);
            bytes[i * 2] = (byte) (half >> 8);
            bytes[i * 2 + 1] = (byte) half;
        }
        output.write(bytes);
    }

    private static void readHalf(DataInput input, float[] values) throws IOException {
        byte[] bytes = new byte[values.length * 2];
        input.readFully(bytes);
        for (int i = 0; i < values.length; i++) {
            values[i] = Half.toFloat((short) (bytes[i * 2] << 8 | bytes[i * 2 + 1] & 0xFF));
        }
    }
}

package com.projectnemesis.brain;

import com.projectnemesis.brain.net.Half;
import com.projectnemesis.brain.net.Kernel;
import com.projectnemesis.brain.net.Region;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The mathematics of the network. */
class NetworkTest {
    @Test
    void multipliesLikeOnPaper() {
        float[] out = new float[4];
        new Kernel().forward(new float[]{1, 2, 0, 3}, 0, new float[][]{{5, 6}, {7, 8}}, out, 0, 2, 2, 2);
        assertArrayEquals(new float[]{19, 22, 21, 24}, out);
        float[] back = new float[4];
        new Kernel().backward(new float[]{1, 0, 0, 1}, new float[][]{{5, 6}, {7, 8}}, back, 2, 2, 2);
        assertArrayEquals(new float[]{5, 7, 6, 8}, back);
    }

    @ParameterizedTest
    @ValueSource(floats = {0.0F, 1.0F, -1.0F, 0.33325F, 6.1E-5F, -123.4375F, 65504.0F})
    void halfPrecisionKeepsWhatMatters(float value) {
        assertEquals(value, Half.toFloat(Half.fromFloat(value)), Math.abs(value) * 0.0005F + 1.0E-6F);
    }

    /** The slope that backpropagation computes has to match the slope that one gets by trying. */
    @Test
    void gradientsAreRight() {
        Random random = new Random(7);
        int in = 6;
        int out = 3;
        Region region = new Region(in, out).initialize(random);
        float[] x = new float[in];
        for (int i = 0; i < in; i++) {
            x[i] = (float) random.nextGaussian();
        }
        float[] hidden = new float[Region.HIDDEN];
        float[] y = new float[out];
        region.forward(x, 0, hidden, 0, y, 0, 1);
        float[] dx = new float[in];
        // The loss is the sum of all outputs, so its slope for every output is 1
        region.backward(x, 0, hidden, new float[]{1, 1, 1}, new float[Region.HIDDEN], dx, 1);
        for (int i = 0; i < in; i++) {
            float step = 0.01F;
            x[i] += step;
            float up = sum(region, x);
            x[i] -= 2 * step;
            float down = sum(region, x);
            x[i] += step;
            assertEquals((up - down) / (2 * step), dx[i], 0.02F, "input " + i);
        }
    }

    private static float sum(Region region, float[] x) {
        float[] y = new float[region.output.out];
        region.forward(x, 0, new float[Region.HIDDEN], 0, y, 0, 1);
        float sum = 0;
        for (float value : y) {
            sum += value;
        }
        return sum;
    }

    @Test
    void learnsASimpleTask() {
        Random random = new Random(3);
        Region region = new Region(2, 1).initialize(random);
        float first = 0;
        float last = 0;
        for (int step = 0; step < 400; step++) {
            float a = random.nextFloat() * 2 - 1;
            float b = random.nextFloat() * 2 - 1;
            float[] x = {a, b};
            float[] hidden = new float[Region.HIDDEN];
            float[] y = new float[1];
            region.forward(x, 0, hidden, 0, y, 0, 1);
            float error = y[0] - a * b;
            region.backward(x, 0, hidden, new float[]{error}, new float[Region.HIDDEN], null, 1);
            region.hidden.step(0.002F, 1);
            region.output.step(0.002F, 1);
            if (step < 50) {
                first += error * error;
            }
            if (step >= 350) {
                last += error * error;
            }
        }
        assertTrue(last < first * 0.5F, first + " -> " + last);
    }
}

package com.projectnemesis.brain.net;

/**
 * The three matrix operations a network needs. All matrices are stored row by row in plain arrays.
 *
 * <p>In the game this class is used as it is. Its loops are written so that the Java compiler can turn them into vector
 * instructions, and they work in blocks that fit into the processor cache. The training program swaps in a native
 * library with the same results.
 */
public class Kernel {
    /** This many weight rows are used for the whole batch before the next ones are loaded into the cache. */
    private static final int BLOCK = 64;
    private static Kernel active = new Kernel();

    public static Kernel get() {
        return active;
    }

    public static void use(Kernel kernel) {
        active = kernel;
    }

    /** {@code out[m x n] = a[m x k] * w[k x n]}. Zeros in {@code a} cost nothing, and after ReLU many values are zero. */
    public void forward(float[] a, int aOffset, float[] w, float[] out, int outOffset, int m, int k, int n) {
        java.util.Arrays.fill(out, outOffset, outOffset + m * n, 0.0F);
        for (int block = 0; block < k; block += BLOCK) {
            int rows = Math.min(BLOCK, k - block);
            for (int i = 0; i < m; i++) {
                addRows(a, aOffset + i * k + block, 1, w, block * n, rows, n, out, outOffset + i * n);
            }
        }
    }

    /** {@code grad[k x n] += a[m x k]^T * d[m x n]}, the gradient of the weights. */
    public void gradient(float[] a, int aOffset, float[] d, float[] grad, int m, int k, int n) {
        for (int block = 0; block < m; block += BLOCK) {
            int rows = Math.min(BLOCK, m - block);
            for (int j = 0; j < k; j++) {
                addRows(a, aOffset + block * k + j, k, d, block * n, rows, n, grad, j * n);
            }
        }
    }

    /** {@code out[m x k] = d[m x n] * w[k x n]^T}, the gradient for the layer below. */
    public void backward(float[] d, float[] w, float[] out, int m, int k, int n) {
        float[] turned = new float[k * n];
        for (int j = 0; j < k; j++) {
            for (int c = 0; c < n; c++) {
                turned[c * k + j] = w[j * n + c];
            }
        }
        Kernel.this.plainForward(d, turned, out, m, n, k);
    }

    private void plainForward(float[] a, float[] w, float[] out, int m, int k, int n) {
        java.util.Arrays.fill(out, 0, m * n, 0.0F);
        for (int block = 0; block < k; block += BLOCK) {
            int rows = Math.min(BLOCK, k - block);
            for (int i = 0; i < m; i++) {
                addRows(a, i * k + block, 1, w, block * n, rows, n, out, i * n);
            }
        }
    }

    /** Adds {@code rows} rows of {@code x}, each times its factor, to one row of {@code y}. Four at once saves memory traffic. */
    private static void addRows(float[] factors, int factorOffset, int factorStep, float[] x, int xOffset, int rows, int n,
                                float[] y, int yOffset) {
        int found = 0;
        float f0 = 0, f1 = 0, f2 = 0;
        int r0 = 0, r1 = 0, r2 = 0;
        for (int row = 0; row < rows; row++) {
            float f = factors[factorOffset + row * factorStep];
            if (f == 0.0F) {
                continue;
            }
            int r = xOffset + row * n;
            if (found == 0) {
                f0 = f;
                r0 = r;
                found = 1;
            } else if (found == 1) {
                f1 = f;
                r1 = r;
                found = 2;
            } else if (found == 2) {
                f2 = f;
                r2 = r;
                found = 3;
            } else {
                addFour(f0, r0, f1, r1, f2, r2, f, r, x, n, y, yOffset);
                found = 0;
            }
        }
        if (found > 0) {
            addOne(f0, r0, x, n, y, yOffset);
        }
        if (found > 1) {
            addOne(f1, r1, x, n, y, yOffset);
        }
        if (found > 2) {
            addOne(f2, r2, x, n, y, yOffset);
        }
    }

    private static void addFour(float f0, int r0, float f1, int r1, float f2, int r2, float f3, int r3, float[] x, int n, float[] y, int yOffset) {
        for (int c = 0; c < n; c++) {
            y[yOffset + c] += f0 * x[r0 + c] + f1 * x[r1 + c] + f2 * x[r2 + c] + f3 * x[r3 + c];
        }
    }

    private static void addOne(float f, int r, float[] x, int n, float[] y, int yOffset) {
        for (int c = 0; c < n; c++) {
            y[yOffset + c] += f * x[r + c];
        }
    }
}

package com.projectnemesis.brain.net;

/**
 * The three matrix operations a network needs. Activations are stored in plain arrays, one row after the other. Weights have
 * an array of their own for every row, because then Java can calculate with eight or sixteen numbers at once. It only does
 * that if all arrays in a loop are read at the same position.
 *
 * <p>In the game this class is used as it is. The training program swaps in a native library with the same results.
 */
public class Kernel {
    /** This many weight rows are used for the whole batch before the next ones are loaded into the cache. */
    private static final int BLOCK = 48;
    private static Kernel active = new Kernel();
    /** Rows for intermediate results, so they need not be created again for every call. */
    private static final ThreadLocal<float[][]> SPACE = ThreadLocal.withInitial(() -> new float[0][]);

    public static Kernel get() {
        return active;
    }

    public static void use(Kernel kernel) {
        active = kernel;
    }

    private static float[][] space(int rows, int length) {
        float[][] space = SPACE.get();
        if (space.length < rows || rows > 0 && space[0].length < length) {
            space = new float[Math.max(rows, space.length)][Math.max(length, space.length == 0 ? 0 : space[0].length)];
            SPACE.set(space);
        }
        return space;
    }

    /** {@code out[m x n] = a[m x k] * w[k x n]}. Zeros in {@code a} cost nothing, and after ReLU many values are zero. */
    public void forward(float[] a, int aOffset, float[][] w, float[] out, int outOffset, int m, int k, int n) {
        float[][] sums = space(m, n);
        for (int i = 0; i < m; i++) {
            java.util.Arrays.fill(sums[i], 0, n, 0.0F);
        }
        for (int block = 0; block < k; block += BLOCK) {
            int rows = Math.min(BLOCK, k - block);
            for (int i = 0; i < m; i++) {
                addRows(a, aOffset + i * k + block, 1, w, block, rows, n, sums[i]);
            }
        }
        for (int i = 0; i < m; i++) {
            System.arraycopy(sums[i], 0, out, outOffset + i * n, n);
        }
    }

    /** {@code grad[k x n] += a[m x k]^T * d[m x n]}, the gradient of the weights. */
    public void gradient(float[] a, int aOffset, float[] d, float[][] grad, int m, int k, int n) {
        float[][] errors = space(m, n);
        for (int i = 0; i < m; i++) {
            System.arraycopy(d, i * n, errors[i], 0, n);
        }
        for (int block = 0; block < m; block += BLOCK) {
            int rows = Math.min(BLOCK, m - block);
            for (int j = 0; j < k; j++) {
                addRows(a, aOffset + block * k + j, k, errors, block, rows, n, grad[j]);
            }
        }
    }

    /** {@code out[m x k] = d[m x n] * w[k x n]^T}, the gradient for the layer below. */
    public void backward(float[] d, float[][] w, float[] out, int m, int k, int n) {
        float[][] turned = new float[n][k];
        for (int j = 0; j < k; j++) {
            float[] row = w[j];
            for (int c = 0; c < n; c++) {
                turned[c][j] = row[c];
            }
        }
        float[] sum = new float[k];
        for (int i = 0; i < m; i++) {
            java.util.Arrays.fill(sum, 0.0F);
            addRows(d, i * n, 1, turned, 0, n, k, sum);
            System.arraycopy(sum, 0, out, i * k, k);
        }
    }

    /** Adds {@code rows} rows of {@code x}, each times its factor, to {@code y}. Four at once saves memory traffic. */
    private static void addRows(float[] factors, int factorOffset, int factorStep, float[][] x, int first, int rows, int n, float[] y) {
        int found = 0;
        float f0 = 0, f1 = 0, f2 = 0;
        int r0 = 0, r1 = 0, r2 = 0;
        for (int row = 0; row < rows; row++) {
            float f = factors[factorOffset + row * factorStep];
            if (f == 0.0F) {
                continue;
            }
            int r = first + row;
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
                addFour(f0, x[r0], f1, x[r1], f2, x[r2], f, x[r], n, y);
                found = 0;
            }
        }
        if (found > 0) {
            addOne(f0, x[r0], n, y);
        }
        if (found > 1) {
            addOne(f1, x[r1], n, y);
        }
        if (found > 2) {
            addOne(f2, x[r2], n, y);
        }
    }

    private static void addFour(float f0, float[] x0, float f1, float[] x1, float f2, float[] x2, float f3, float[] x3, int n, float[] y) {
        for (int c = 0; c < n; c++) {
            y[c] += f0 * x0[c] + f1 * x1[c] + f2 * x2[c] + f3 * x3[c];
        }
    }

    private static void addOne(float f, float[] x, int n, float[] y) {
        for (int c = 0; c < n; c++) {
            y[c] += f * x[c];
        }
    }
}

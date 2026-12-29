package com.projectnemesis.training;

import com.projectnemesis.brain.net.Kernel;

/** Same results as {@link Kernel}, much faster. Only used to train the instinct before the mod is released. */
public final class NativeKernel extends Kernel {
    public NativeKernel(String library) {
        System.load(library);
    }

    @Override
    public native void forward(float[] a, int aOffset, float[][] w, float[] out, int outOffset, int m, int k, int n);

    @Override
    public native void gradient(float[] a, int aOffset, float[] d, float[][] grad, int m, int k, int n);

    @Override
    public native void backward(float[] d, float[][] w, float[] out, int m, int k, int n);
}

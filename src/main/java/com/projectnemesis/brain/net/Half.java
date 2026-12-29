package com.projectnemesis.brain.net;

/** Converts between float and the 16 bit half precision format. Java only has this built in since version 20. */
public final class Half {
    private Half() {
    }

    public static short fromFloat(float value) {
        int bits = Float.floatToIntBits(value);
        int sign = bits >>> 16 & 0x8000;
        int rounded = (bits & 0x7FFFFFFF) + 0x1000;
        if (rounded >= 0x47800000) {
            // Weights are never that large. Values beyond the range become the largest possible one.
            return (short) (sign | 0x7BFF);
        }
        if (rounded >= 0x38800000) {
            return (short) (sign | rounded - 0x38000000 >>> 13);
        }
        if (rounded < 0x33000000) {
            return (short) sign;
        }
        int exponent = (bits & 0x7FFFFFFF) >>> 23;
        return (short) (sign | ((bits & 0x7FFFFF | 0x800000) + (0x800000 >>> exponent - 102) >>> 126 - exponent));
    }

    public static float toFloat(short half) {
        int mantissa = half & 0x3FF;
        int exponent = half & 0x7C00;
        int sign = (half & 0x8000) << 16;
        if (exponent != 0) {
            return Float.intBitsToFloat(sign | (exponent << 13) + 0x38000000 | mantissa << 13);
        }
        return (sign == 0 ? 1.0F : -1.0F) * mantissa * 5.9604645E-8F;
    }
}

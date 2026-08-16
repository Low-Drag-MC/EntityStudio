package com.lowdragmc.entitystudio.core.io;

/**
 * Lossless float[] <-> int[] bit packing. NBT has no float array tag; bulk data is stored
 * as IntArrayTag with {@link Float#floatToIntBits} packing (03 §4).
 */
public final class FloatPacking {
    private FloatPacking() {
    }

    public static int[] pack(float[] floats) {
        int[] ints = new int[floats.length];
        for (int i = 0; i < floats.length; i++) {
            ints[i] = Float.floatToIntBits(floats[i]);
        }
        return ints;
    }

    public static float[] unpack(int[] ints) {
        float[] floats = new float[ints.length];
        for (int i = 0; i < ints.length; i++) {
            floats[i] = Float.intBitsToFloat(ints[i]);
        }
        return floats;
    }
}

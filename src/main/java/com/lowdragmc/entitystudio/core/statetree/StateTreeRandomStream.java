package com.lowdragmc.entitystudio.core.statetree;

/**
 * Unreal's {@code FRandomStream}, draw for draw ({@code Engine/Source/Runtime/Core/Public/Math/RandomStream.h}): a tree
 * seeded the same picks the same random children and waits the same delays as Unreal's would (doc 52 §3.1). One per
 * running tree, seeded at Start; its three consumers are a transition delay, Try Select Children At Random and At Random
 * Weighted By Utility.
 */
public final class StateTreeRandomStream {

    private int seed;

    public StateTreeRandomStream() {}

    public StateTreeRandomStream(int seed) {
        initialize(seed);
    }

    /** Unreal's {@code Initialize}. */
    public void initialize(int seed) {
        this.seed = seed;
    }

    public int seed() {
        return seed;
    }

    /** Unreal's {@code MutateSeed}: {@code seed * 196314165 + 907633515}, mod 2³². */
    private void mutate() {
        seed = seed * 196314165 + 907633515;
    }

    /** A float in [0, 1) — Unreal's {@code GetFraction}. */
    public float frac() {
        mutate();
        return Float.intBitsToFloat(0x3F800000 | (seed >>> 9)) - 1.0f;
    }

    /** Unreal's {@code FRand}. */
    public float fRand() {
        return frac();
    }

    /** Unreal's {@code RandHelper}: in [0, a), truncated; 0 without a draw when {@code a <= 0}. */
    public int randHelper(int a) {
        return a > 0 ? (int) (frac() * (float) a) : 0;
    }

    /** Unreal's {@code RandRange}: inclusive at both ends; one draw, none when {@code max < min}. */
    public int randRange(int min, int max) {
        int range = (max - min) + 1;
        return min + randHelper(range);
    }
}

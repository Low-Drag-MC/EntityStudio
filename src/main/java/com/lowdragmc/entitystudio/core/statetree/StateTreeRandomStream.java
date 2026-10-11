package com.lowdragmc.entitystudio.core.statetree;

/**
 * <b>Unreal's {@code FRandomStream}, draw for draw</b> ({@code Engine/Source/Runtime/Core/Public/Math/RandomStream.h}): a
 * tree seeded the same picks the same random children and waits the same delays as Unreal's would (doc 52 §3.1). One per
 * running tree, seeded at Start; its three consumers are a transition delay, Try Select Children At Random and At Random
 * Weighted By Utility.
 */
public final class StateTreeRandomStream {

    private int seed;

    public StateTreeRandomStream() {
    }

    public StateTreeRandomStream(int seed) {
        initialize(seed);
    }

    /** {@code RandomStream.h:63-67}. */
    public void initialize(int seed) {
        this.seed = seed;
    }

    public int seed() {
        return seed;
    }

    /** {@code RandomStream.h:362-365}: {@code seed * 196314165 + 907633515}, mod 2³². */
    private void mutate() {
        seed = seed * 196314165 + 907633515;
    }

    /** A float in [0, 1) — {@code RandomStream.h:115-124}. */
    public float frac() {
        mutate();
        return Float.intBitsToFloat(0x3F800000 | (seed >>> 9)) - 1.0f;
    }

    /** {@code FRand} ({@code RandomStream.h:176-179}). */
    public float fRand() {
        return frac();
    }

    /** {@code RandHelper} ({@code RandomStream.h:186-190}): in [0, a), truncated; 0 without a draw when {@code a <= 0}. */
    public int randHelper(int a) {
        return a > 0 ? (int) (frac() * (float) a) : 0;
    }

    /** {@code RandRange} ({@code RandomStream.h:209-214}): inclusive at both ends; one draw, none when {@code max < min}. */
    public int randRange(int min, int max) {
        int range = (max - min) + 1;
        return min + randHelper(range);
    }
}

package com.lowdragmc.entitystudio.core.rigvm;

/**
 * What one call instruction runs: a node's method, with its arguments taken out of the registers the instruction
 * names. Written by the build for each {@link RigUnit}, as a lambda that reads {@code m.f[a[0]]} and the like and
 * calls the method directly.
 */
@FunctionalInterface
public interface RigOp {

    /**
     * @param m       the instance's memory
     * @param a       the registers of the node's pins, in the order {@link RigUnitInfo#pins} lists them
     * @param context what the program runs in; a node that wants it casts it to what it asked for
     */
    void run(RigMemory m, int[] a, Object context);
}

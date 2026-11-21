package com.lowdragmc.entitystudio.core.rigvm.units;

import com.lowdragmc.entitystudio.core.rigvm.RigUnits;

/** The nodes every graph has, whatever it runs in: numbers, vectors, rotations, transforms, arrays, text. */
public final class RigCoreUnits {

    private RigCoreUnits() {}

    private static boolean registered;

    /** Registers them, once. The compiler does this before it looks any node up. */
    public static synchronized void ensureRegistered() {
        if (registered) {
            return;
        }
        registered = true;
        RigUnits.register(RigMathUnits.class);
        RigUnits.register(RigVectorUnits.class);
        RigUnits.register(RigQuatUnits.class);
        RigUnits.register(RigTransformUnits.class);
        RigUnits.register(RigGeometryUnits.class);
        RigUnits.register(RigSimulationUnits.class);
        RigUnits.register(RigAnimationUnits.class);
        RigUnits.register(RigTextUnits.class);
        RigArrayUnits.register();
        RigGenericUnits.register();
    }
}

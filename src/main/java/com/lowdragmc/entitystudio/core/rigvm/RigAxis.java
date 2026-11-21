package com.lowdragmc.entitystudio.core.rigvm;

import org.joml.Vector3f;
import org.joml.Vector3fc;

/** One of the three axes: what a node that works along one, or mirrors across one, is told which by. */
public enum RigAxis {
    X,
    Y,
    Z;

    /** A vector's number along this axis. */
    public float of(Vector3fc vector) {
        return vector.get(ordinal());
    }

    /** Sets a vector's number along this axis. */
    public Vector3f set(Vector3f vector, float value) {
        return vector.setComponent(ordinal(), value);
    }
}

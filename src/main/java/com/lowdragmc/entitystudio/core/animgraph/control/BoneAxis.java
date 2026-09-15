package com.lowdragmc.entitystudio.core.animgraph.control;

import org.joml.Quaternionfc;
import org.joml.Vector3f;

/** One of a bone's own axes, or none — Unreal's {@code EAxis::Type} as the leg nodes use it. */
public enum BoneAxis {
    None,
    X,
    Y,
    Z;

    /** The axis of a bone with rotation {@code rotation}, in the frame that rotation is in; zero for {@link #None}. */
    public Vector3f of(Quaternionfc rotation, Vector3f dest) {
        switch (this) {
            case X -> dest.set(1f, 0f, 0f);
            case Y -> dest.set(0f, 1f, 0f);
            case Z -> dest.set(0f, 0f, 1f);
            default -> {
                return dest.set(0f, 0f, 0f);
            }
        }
        return rotation.transform(dest);
    }
}

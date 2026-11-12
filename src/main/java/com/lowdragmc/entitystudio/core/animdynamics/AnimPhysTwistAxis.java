package com.lowdragmc.entitystudio.core.animdynamics;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Which of a bone's own axes an angular range treats as the <b>twist</b> axis — Unreal's
 * {@code AnimPhysTwistAxis}. The other two are the swing axes, and each of the three gets its own
 * pair of limits out of {@code AngularLimitsMin/Max}.
 */
public enum AnimPhysTwistAxis {
    AxisX,
    AxisY,
    AxisZ;

    /** The unit vector of this axis. */
    public Vector3f unit(Vector3f dest) {
        return switch (this) {
            case AxisX -> dest.set(1f, 0f, 0f);
            case AxisY -> dest.set(0f, 1f, 0f);
            case AxisZ -> dest.set(0f, 0f, 1f);
        };
    }

    /** This axis of a frame, in the frame's parent space. */
    public Vector3f of(Quaternionf frame, Vector3f dest) {
        return frame.transform(unit(dest));
    }
}

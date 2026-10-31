package com.lowdragmc.entitystudio.core.physics;

import org.joml.Quaternionf;
import org.joml.Quaternionfc;

/**
 * A constraint's angles as its limits measure them, radians: the child frame relative to the parent frame split into a
 * twist about x and a swing whose rotation vector's z and y parts are swing 1 and swing 2 — MineBox3D's
 * {@code b3GetConstraintAngles}, so what the editor shows and what the generator measures in animations is what the joint
 * holds.
 */
public final class JointAngles {

    public float twist;
    public float swing1;
    public float swing2;
    /** The whole swing's angle */
    public float swing;

    private final Quaternionf scratch = new Quaternionf();

    /** The angles of {@code childFrame} relative to {@code parentFrame}, both turned into one space. */
    public JointAngles set(Quaternionfc parentFrame, Quaternionfc childFrame) {
        return set(parentFrame.invert(scratch).mul(childFrame));
    }

    public JointAngles set(Quaternionfc relative) {
        float x = relative.x(), y = relative.y(), z = relative.z(), w = relative.w();
        if (w < 0) {
            x = -x;
            y = -y;
            z = -z;
            w = -w;
        }
        float n = (float) Math.sqrt(x * x + w * w);
        if (n < 1.0e-6f) {
            // a half turn of swing, which leaves no twist to speak of
            float length = (float) Math.sqrt(y * y + z * z);
            twist = 0;
            swing = (float) Math.PI;
            swing1 = length > 0 ? (float) Math.PI * z / length : (float) Math.PI;
            swing2 = length > 0 ? (float) Math.PI * y / length : 0;
            return this;
        }
        twist = 2 * (float) Math.atan2(x, w);
        float sy = (w * y - x * z) / n;
        float sz = (w * z + x * y) / n;
        float sl = (float) Math.sqrt(sy * sy + sz * sz);
        swing = 2 * (float) Math.atan2(sl, n);
        float k = sl > 1.0e-9f ? swing / sl : 2;
        swing1 = k * sz;
        swing2 = k * sy;
        return this;
    }
}

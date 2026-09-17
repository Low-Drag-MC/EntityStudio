package com.lowdragmc.entitystudio.core.ik;

import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>Keeping a bone within a range of its bind pose</b> — Unreal's
 * {@code AnimationCore::ConstrainAngularRangeUsingEuler} ({@code AnimationCore/Private/AngularLimit.cpp}),
 * the whole of what an {@code Apply Limits} node does.
 *
 * <p>The rotation is measured <b>against the bind pose</b>, decomposed into Euler angles, each one
 * clamped, and put back. Unreal's own comment calls it "simple clamping of euler angles" and says
 * it might be better as a swing/twist decomposition with an ellipsoid clamp — it is not, in 5.8,
 * and neither is this.
 *
 * <p>⚠️ <b>The axes are ours, not Unreal's.</b> Unreal maps the limit vector's X to <i>Yaw</i>, Y to
 * <i>Pitch</i> and Z to <i>Roll</i> — so its "X" is a turn about Z. Here X, Y and Z are turns about
 * X, Y and Z, which is what {@code Modify Bone}'s rotation pin already means in this editor, and
 * two nodes whose X means two different things is worse than a departure from Unreal's spelling.
 * Doc 36 §4 records it.
 */
public final class AngularLimit {

    /** Unreal's {@code FRotator::Equals} tolerance: below this the limit did nothing. */
    private static final float SAME_DEGREES = 1e-4f;

    private AngularLimit() {
    }

    /**
     * Clamps {@code inOut} so it stays within {@code min}..{@code max} degrees of {@code ref}.
     *
     * <p>⚠️ The delta is {@code ref * bone⁻¹} and the result is {@code clampedDelta⁻¹ * ref} —
     * Unreal's order, and it matters: the identity case has to come back as the bone itself, which
     * it does only with those two inverses on those two sides.
     *
     * @param scratch two quaternions and a vector this borrows, so a frame allocates nothing
     * @return whether anything was actually clamped
     */
    public static boolean constrain(Quaternionf inOut, Quaternionfc ref, Vector3fc min, Vector3fc max,
                                    Scratch scratch) {
        Quaternionf delta = scratch.delta.set(ref).mul(scratch.inverse.set(inOut).invert());
        delta.getEulerAnglesXYZ(scratch.euler);
        float x = (float) Math.toDegrees(scratch.euler.x);
        float y = (float) Math.toDegrees(scratch.euler.y);
        float z = (float) Math.toDegrees(scratch.euler.z);
        float cx = Math.max(min.x(), Math.min(max.x(), x));
        float cy = Math.max(min.y(), Math.min(max.y(), y));
        float cz = Math.max(min.z(), Math.min(max.z(), z));
        boolean changed = Math.abs(cx - x) > SAME_DEGREES
                || Math.abs(cy - y) > SAME_DEGREES
                || Math.abs(cz - z) > SAME_DEGREES;
        if (!changed) {
            return false;
        }
        scratch.clamped.rotationXYZ((float) Math.toRadians(cx), (float) Math.toRadians(cy),
                (float) Math.toRadians(cz));
        inOut.set(scratch.clamped).invert().mul(ref).normalize();
        return true;
    }

    /** Borrowed working values — these run per bone, per frame, on a worker. */
    public static final class Scratch {
        private final Quaternionf delta = new Quaternionf();
        private final Quaternionf inverse = new Quaternionf();
        private final Quaternionf clamped = new Quaternionf();
        private final Vector3f euler = new Vector3f();
    }
}

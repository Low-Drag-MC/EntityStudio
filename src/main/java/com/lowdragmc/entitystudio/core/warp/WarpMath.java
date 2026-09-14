package com.lowdragmc.entitystudio.core.warp;

import com.lowdragmc.entitystudio.core.montage.MontageRootMotion;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import org.joml.Vector3f;

/**
 * The three conventions every warp calculation has to agree on, written once.
 *
 * <h2>Two spaces</h2>
 *
 * <p><b>Model space</b> is the clip author's: mesh units, the model facing {@code −Z}. A montage's
 * root motion is extracted in it ({@code MontageRootMotion.accumulate}). <b>World space</b> is the
 * level's: blocks, the body facing its {@code MoveState.yaw}. The way between them is the two
 * steps the renderer takes for the mesh — scale by the prefab's model scale, then turn by
 * {@code 180° − yaw} ({@link MontageRootMotion#MODEL_HALF_TURN}; see {@code MontageRootMotionMove}).
 * Warping happens in model space, so that a clamp "no faster than three times the animation" is
 * measured in the animation's own units, and the target is brought in through {@link #worldToModel}.
 *
 * <h2>Two yaws</h2>
 *
 * <p>A body's yaw is Minecraft's: degrees, 0 faces {@code +Z}, 90 faces {@code −X}. A clip's root
 * yaw ({@code RootMotionTrack.sampleYaw}) is a rotation about {@code +Y} in radians in the right-
 * handed sense, which turns the model's forward ({@code −Z}) toward {@code −X} for a positive angle.
 * Under the half turn those two run in <b>opposite</b> directions: a root that turns {@code +θ}
 * in the clip is a body whose yaw went down by {@code θ}. {@link #modelYawToBodyDeg} is that
 * sign, and it is the one place it is written.
 */
public final class WarpMath {

    private WarpMath() {
    }

    /** Into [−180, 180). */
    public static float wrapDeg(float degrees) {
        return MovementUtils.wrapDegrees(degrees);
    }

    /** A clip's root yaw (radians, about {@code +Y}) as a change of body yaw (degrees) — see the class note. */
    public static float modelYawToBodyDeg(float radians) {
        return -(float) Math.toDegrees(radians);
    }

    /** The turn the mesh is drawn with for a body at {@code bodyYawDeg}, in radians, for {@code Vector3f.rotateY}. */
    public static float modelTurn(float bodyYawDeg) {
        return (float) Math.toRadians(MontageRootMotion.MODEL_HALF_TURN - bodyYawDeg);
    }

    /** A model-space vector on a body facing {@code bodyYawDeg}, in blocks — the renderer's two steps. */
    public static Vector3f modelToWorld(Vector3f model, float bodyYawDeg, float modelScale, Vector3f dest) {
        return dest.set(model).mul(modelScale).rotateY(modelTurn(bodyYawDeg));
    }

    /** The way back: a world vector into the model space of a body facing {@code bodyYawDeg}. */
    public static Vector3f worldToModel(Vector3f world, float bodyYawDeg, float modelScale, Vector3f dest) {
        dest.set(world).rotateY(-modelTurn(bodyYawDeg));
        return modelScale == 0f ? dest.set(0f) : dest.div(modelScale);
    }

    /** The body yaw that faces from {@code (fromX, fromZ)} toward {@code (toX, toZ)}; 0 when they coincide. */
    public static float facingYaw(float fromX, float fromZ, float toX, float toZ) {
        return facingYaw(toX - fromX, toZ - fromZ);
    }

    /** The same for a world position pair, subtracted as doubles first — see {@link WarpTarget}. */
    public static float facingYaw(double fromX, double fromZ, double toX, double toZ) {
        return facingYaw((float) (toX - fromX), (float) (toZ - fromZ));
    }

    /** The body yaw that faces along {@code (dx, dz)}; 0 for no direction. */
    public static float facingYaw(float dx, float dz) {
        if (dx * dx + dz * dz < 1e-12f) {
            return 0f;
        }
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    /** The direction a body at {@code yawDeg} faces, horizontal, unit length. */
    public static Vector3f forward(float yawDeg, Vector3f dest) {
        double rad = Math.toRadians(yawDeg);
        return dest.set(-(float) Math.sin(rad), 0f, (float) Math.cos(rad));
    }

    /** The direction to that body's right, horizontal, unit length: west for a body facing south. */
    public static Vector3f right(float yawDeg, Vector3f dest) {
        double rad = Math.toRadians(yawDeg);
        return dest.set(-(float) Math.cos(rad), 0f, -(float) Math.sin(rad));
    }

    /** {@code FMath::FindDeltaAngleDegrees}: the shortest signed turn from {@code a} to {@code b}. */
    public static float deltaAngleDeg(float a, float b) {
        return wrapDeg(b - a);
    }

    /** Whether a vector is shorter than {@code tolerance} — {@code FVector::IsNearlyZero(tolerance)}. */
    public static boolean nearlyZero(float x, float y, float z, float tolerance) {
        return Math.abs(x) <= tolerance && Math.abs(y) <= tolerance && Math.abs(z) <= tolerance;
    }
}

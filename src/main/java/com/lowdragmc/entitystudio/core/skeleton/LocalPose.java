package com.lowdragmc.entitystudio.core.skeleton;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A pose in joint-local space, stored as structure-of-arrays for cache-friendly blending.
 * All pose blending happens on LocalPose instances; conversion to model space is done by
 * {@link ModelPose#computeFrom(Skeleton, LocalPose)}.
 *
 * <p>Instances are mutable and meant to be pooled/reused; the animation evaluator never
 * allocates poses in steady state.
 */
public final class LocalPose {
    private final int size;
    private final float[] tx, ty, tz;
    private final float[] rx, ry, rz, rw;
    private final float[] sx, sy, sz;

    public LocalPose(int size) {
        this.size = size;
        tx = new float[size];
        ty = new float[size];
        tz = new float[size];
        rx = new float[size];
        ry = new float[size];
        rz = new float[size];
        rw = new float[size];
        sx = new float[size];
        sy = new float[size];
        sz = new float[size];
        identity();
    }

    public int size() {
        return size;
    }

    /** Resets every joint to identity (no translation, identity rotation, unit scale). */
    public void identity() {
        for (int i = 0; i < size; i++) {
            tx[i] = 0;
            ty[i] = 0;
            tz[i] = 0;
            rx[i] = 0;
            ry[i] = 0;
            rz[i] = 0;
            rw[i] = 1;
            sx[i] = 1;
            sy[i] = 1;
            sz[i] = 1;
        }
    }

    /**
     * Resets every joint to the <b>additive</b> identity — Unreal's
     * {@code FCompactPose::ResetToAdditiveIdentity}, whose {@code AdditiveIdentity} is
     * {@code (Quat::Identity, ZeroVector, ZeroVector)} ({@code TransformNonVectorized.h:1084}).
     *
     * <p>⚠️⚠️ <b>The neutral scale of an additive pose is 0, not 1</b>: an additive pose stores
     * "how much bigger", and {@link #accumulateAdditive} applies it as {@code scale *= (1 + delta)}.
     * A pose reset with {@link #identity} and then accumulated would multiply every joint's scale by
     * two — which is what makes this a separate method rather than a flag.
     */
    public void additiveIdentity() {
        for (int i = 0; i < size; i++) {
            tx[i] = 0;
            ty[i] = 0;
            tz[i] = 0;
            rx[i] = 0;
            ry[i] = 0;
            rz[i] = 0;
            rw[i] = 1;
            sx[i] = 0;
            sy[i] = 0;
            sz[i] = 0;
        }
    }

    public void copyFrom(LocalPose other) {
        if (other.size != size) throw new IllegalArgumentException("pose size mismatch: " + other.size + " != " + size);
        System.arraycopy(other.tx, 0, tx, 0, size);
        System.arraycopy(other.ty, 0, ty, 0, size);
        System.arraycopy(other.tz, 0, tz, 0, size);
        System.arraycopy(other.rx, 0, rx, 0, size);
        System.arraycopy(other.ry, 0, ry, 0, size);
        System.arraycopy(other.rz, 0, rz, 0, size);
        System.arraycopy(other.rw, 0, rw, 0, size);
        System.arraycopy(other.sx, 0, sx, 0, size);
        System.arraycopy(other.sy, 0, sy, 0, size);
        System.arraycopy(other.sz, 0, sz, 0, size);
    }

    /**
     * Blends this pose towards {@code other}: translation/scale lerp per component; rotation
     * nlerp on the shorter arc ({@code other}'s quaternion is negated when the dot product is
     * negative) followed by normalization. {@code t} is expected in [0, 1]: 0 keeps this pose,
     * 1 copies {@code other}. Zero allocation.
     */
    public void blendWith(LocalPose other, float t) {
        if (other.size != size) throw new IllegalArgumentException("pose size mismatch: " + other.size + " != " + size);
        for (int i = 0; i < size; i++) {
            blendJoint(other, i, t);
        }
    }

    /**
     * Per-joint-weight variant of {@link #blendWith}: joint {@code i} is blended with
     * {@code weights[i]} (0 keeps this pose and skips all math, 1 copies {@code other}).
     */
    public void blendPerJoint(LocalPose other, float[] weights) {
        if (other.size != size) throw new IllegalArgumentException("pose size mismatch: " + other.size + " != " + size);
        if (weights.length != size)
            throw new IllegalArgumentException("weights length " + weights.length + " != pose size " + size);
        for (int i = 0; i < size; i++) {
            float w = weights[i];
            if (w > 0f) {
                blendJoint(other, i, w);
            }
        }
    }

    /**
     * {@link #blendWith} for one joint — what a skeletal control uses to walk only the bones it
     * wrote back towards the animation, rather than paying a full-pose lerp for three bones.
     */
    public void blendJoint(int joint, LocalPose other, float t) {
        blendJoint(other, joint, t);
    }

    /** Copies one joint's three channels from {@code other}. */
    public void copyJoint(int joint, LocalPose other) {
        copyJoint(joint, other, joint);
    }

    /** Copies joint {@code from} of {@code other} into joint {@code joint} — a pose of another rig, matched by name. */
    public void copyJoint(int joint, LocalPose other, int from) {
        tx[joint] = other.tx[from];
        ty[joint] = other.ty[from];
        tz[joint] = other.tz[from];
        rx[joint] = other.rx[from];
        ry[joint] = other.ry[from];
        rz[joint] = other.rz[from];
        rw[joint] = other.rw[from];
        sx[joint] = other.sx[from];
        sy[joint] = other.sy[from];
        sz[joint] = other.sz[from];
    }

    private void blendJoint(LocalPose o, int i, float t) {
        tx[i] += (o.tx[i] - tx[i]) * t;
        ty[i] += (o.ty[i] - ty[i]) * t;
        tz[i] += (o.tz[i] - tz[i]) * t;
        float ox = o.rx[i], oy = o.ry[i], oz = o.rz[i], ow = o.rw[i];
        float dot = rx[i] * ox + ry[i] * oy + rz[i] * oz + rw[i] * ow;
        if (dot < 0f) {
            ox = -ox;
            oy = -oy;
            oz = -oz;
            ow = -ow;
        }
        float qx = rx[i] + (ox - rx[i]) * t;
        float qy = ry[i] + (oy - ry[i]) * t;
        float qz = rz[i] + (oz - rz[i]) * t;
        float qw = rw[i] + (ow - rw[i]) * t;
        float len2 = qx * qx + qy * qy + qz * qz + qw * qw;
        if (len2 < 1e-12f) {
            qx = 0;
            qy = 0;
            qz = 0;
            qw = 1;
        } else {
            float inv = 1f / (float) Math.sqrt(len2);
            qx *= inv;
            qy *= inv;
            qz *= inv;
            qw *= inv;
        }
        rx[i] = qx;
        ry[i] = qy;
        rz[i] = qz;
        rw[i] = qw;
        sx[i] += (o.sx[i] - sx[i]) * t;
        sy[i] += (o.sy[i] - sy[i]) * t;
        sz[i] += (o.sz[i] - sz[i]) * t;
    }

    /**
     * Weight below which an additive pose is left out entirely. The same number
     * {@code AnimNode.RELEVANCY_EPS} and {@link com.lowdragmc.entitystudio.core.notify.NotifyEvent#DEFAULT_WEIGHT_THRESHOLD}
     * use, for the same reason; Unreal's is {@code ZERO_ANIMWEIGHT_THRESH}
     * ({@code FAnimWeight::IsRelevant}, {@code AnimTypes.h:666-668}).
     */
    private static final float ADDITIVE_EPS = 1e-4f;

    /**
     * Accumulates an additive pose onto this one at {@code weight} — Unreal's
     * {@code FAnimationRuntime::AccumulateLocalSpaceAdditivePoseInternal}
     * ({@code AnimationRuntime.cpp:1283-1326}), which is
     * {@code FTransform::BlendFromIdentityAndAccumulate} per joint
     * ({@code TransformNonVectorized.h:1082-1099}):
     *
     * <pre>
     * rotation    = delta.rotation * this.rotation   (delta on the left: base first, then delta)
     * translation = this.translation + delta.translation
     * scale       = this.scale * (1 + delta.scale)
     * </pre>
     *
     * <p>⚠️ A partial weight <b>blends the delta down from the additive identity first</b>
     * ({@code DeltaAtom.Blend(AdditiveIdentity, DeltaAtom, weight)}) rather than scaling the
     * quaternion's components: for rotations those are not the same curve, and the difference is
     * exactly what a half-weight additive looks like on screen.
     *
     * <p>Weights at or below {@link #ADDITIVE_EPS} are skipped. That is not an approximation:
     * Unreal's own path blends the delta all the way back to the additive identity at weight 0,
     * which composes to a no-op ({@code TransformNonVectorized.h:379-383}).
     */
    public void accumulateAdditive(LocalPose delta, float weight) {
        if (delta.size != size) throw new IllegalArgumentException("pose size mismatch: " + delta.size + " != " + size);
        if (weight <= ADDITIVE_EPS) {
            return;
        }
        for (int i = 0; i < size; i++) {
            accumulateJoint(delta, i, weight);
        }
    }

    /**
     * Per-joint-weight variant of {@link #accumulateAdditive}: joint {@code i} is accumulated at
     * {@code weights[i]}. This is the form a montage's blend profile needs — Unreal accumulates
     * additive slot poses with the per-bone weight too, while their curves keep the scalar weight
     * ({@code AnimInstanceProxy.cpp:1836-1852} and {@code :1872-1880}).
     */
    public void accumulateAdditivePerJoint(LocalPose delta, float[] weights) {
        if (delta.size != size) throw new IllegalArgumentException("pose size mismatch: " + delta.size + " != " + size);
        if (weights.length != size)
            throw new IllegalArgumentException("weights length " + weights.length + " != pose size " + size);
        for (int i = 0; i < size; i++) {
            if (weights[i] > ADDITIVE_EPS) {
                accumulateJoint(delta, i, weights[i]);
            }
        }
    }

    private void accumulateJoint(LocalPose d, int i, float w) {
        float dqx = d.rx[i], dqy = d.ry[i], dqz = d.rz[i], dqw = d.rw[i];
        float dtx = d.tx[i], dty = d.ty[i], dtz = d.tz[i];
        float dsx = d.sx[i], dsy = d.sy[i], dsz = d.sz[i];
        if (w < 1f - ADDITIVE_EPS) {
            // blend the delta down from the additive identity: nlerp on the shorter arc for the
            // rotation (the identity's dot with the delta is just its w), lerp from zero for the rest
            if (dqw < 0f) {
                dqx = -dqx;
                dqy = -dqy;
                dqz = -dqz;
                dqw = -dqw;
            }
            dqx *= w;
            dqy *= w;
            dqz *= w;
            dqw = 1f + (dqw - 1f) * w;
            float len2 = dqx * dqx + dqy * dqy + dqz * dqz + dqw * dqw;
            if (len2 < 1e-12f) {
                dqx = 0;
                dqy = 0;
                dqz = 0;
                dqw = 1;
            } else {
                float inv = 1f / (float) Math.sqrt(len2);
                dqx *= inv;
                dqy *= inv;
                dqz *= inv;
                dqw *= inv;
            }
            dtx *= w;
            dty *= w;
            dtz *= w;
            dsx *= w;
            dsy *= w;
            dsz *= w;
        }
        float bx = rx[i], by = ry[i], bz = rz[i], bw = rw[i];
        float qw = dqw * bw - dqx * bx - dqy * by - dqz * bz;
        float qx = dqw * bx + dqx * bw + dqy * bz - dqz * by;
        float qy = dqw * by - dqx * bz + dqy * bw + dqz * bx;
        float qz = dqw * bz + dqx * by - dqy * bx + dqz * bw;
        // Unreal normalizes the whole pose after each additive pose (AnimationRuntime.cpp:1280);
        // doing it here is the same result without a second pass over the arrays
        float len2 = qx * qx + qy * qy + qz * qz + qw * qw;
        if (len2 < 1e-12f) {
            rx[i] = 0;
            ry[i] = 0;
            rz[i] = 0;
            rw[i] = 1;
        } else {
            float inv = 1f / (float) Math.sqrt(len2);
            rx[i] = qx * inv;
            ry[i] = qy * inv;
            rz[i] = qz * inv;
            rw[i] = qw * inv;
        }
        tx[i] += dtx;
        ty[i] += dty;
        tz[i] += dtz;
        sx[i] *= 1f + dsx;
        sy[i] *= 1f + dsy;
        sz[i] *= 1f + dsz;
    }

    /**
     * Turns this pose into the additive delta from {@code base} — Unreal's
     * {@code FAnimationRuntime::ConvertPoseToAdditive} / {@code ConvertTransformToAdditive}
     * ({@code AnimationRuntime.cpp:1109-1119}), the exact inverse of {@link #accumulateAdditive}
     * at full weight:
     *
     * <pre>
     * rotation    = this.rotation * base.rotation⁻¹
     * translation = this.translation - base.translation
     * scale       = this.scale / base.scale - 1
     * </pre>
     *
     * <p>A base scale component of zero leaves that component's delta at zero rather than
     * producing an infinity (Unreal's {@code GetSafeScaleReciprocal}).
     */
    public void convertToAdditive(LocalPose base) {
        if (base.size != size) throw new IllegalArgumentException("pose size mismatch: " + base.size + " != " + size);
        for (int i = 0; i < size; i++) {
            // base⁻¹ is its conjugate: the pose's rotations are unit quaternions
            float ix = -base.rx[i], iy = -base.ry[i], iz = -base.rz[i], iw = base.rw[i];
            float ax = rx[i], ay = ry[i], az = rz[i], aw = rw[i];
            float qw = aw * iw - ax * ix - ay * iy - az * iz;
            float qx = aw * ix + ax * iw + ay * iz - az * iy;
            float qy = aw * iy - ax * iz + ay * iw + az * ix;
            float qz = aw * iz + ax * iy - ay * ix + az * iw;
            float len2 = qx * qx + qy * qy + qz * qz + qw * qw;
            if (len2 < 1e-12f) {
                rx[i] = 0;
                ry[i] = 0;
                rz[i] = 0;
                rw[i] = 1;
            } else {
                float inv = 1f / (float) Math.sqrt(len2);
                rx[i] = qx * inv;
                ry[i] = qy * inv;
                rz[i] = qz * inv;
                rw[i] = qw * inv;
            }
            tx[i] -= base.tx[i];
            ty[i] -= base.ty[i];
            tz[i] -= base.tz[i];
            sx[i] = safeRatio(sx[i], base.sx[i]);
            sy[i] = safeRatio(sy[i], base.sy[i]);
            sz[i] = safeRatio(sz[i], base.sz[i]);
        }
    }

    private static float safeRatio(float target, float base) {
        return base == 0f ? 0f : target / base - 1f;
    }

    /**
     * Rewrites every joint's rotation from joint-local into <b>mesh space</b>, leaving translation
     * and scale alone — Unreal's {@code FAnimationRuntime::ConvertPoseToMeshRotation}
     * ({@code AnimationRuntime.cpp:1171-1177}). This is the space a rotation-offset additive (an
     * Aim Offset) is authored in: "turn the spine 30° to the right <i>in the character's frame</i>",
     * which is not the same as 30° around the spine's own parent.
     *
     * <p>Done in place and in index order, which is why it needs the rig rather than a parent
     * array: {@link Skeleton} guarantees {@code joints[i].parent() < i}, so a joint's parent is
     * already in mesh space when the joint is reached. Root joints keep their rotation — their
     * local rotation already <i>is</i> their mesh rotation.
     */
    public void toMeshRotation(Skeleton skeleton) {
        requireRig(skeleton);
        for (int i = 0; i < size; i++) {
            int parent = skeleton.joint(i).parent();
            if (parent >= 0) {
                composeInto(i, parent, i);
            }
        }
    }

    /**
     * The inverse of {@link #toMeshRotation} — Unreal's
     * {@code FAnimationRuntime::ConvertMeshRotationPoseToLocalSpace}
     * ({@code AnimationRuntime.cpp:1201-1208}). Walks joints in reverse so that a joint's parent is
     * still in mesh space when the joint is converted.
     */
    public void meshRotationToLocal(Skeleton skeleton) {
        requireRig(skeleton);
        for (int i = size - 1; i >= 0; i--) {
            int parent = skeleton.joint(i).parent();
            if (parent >= 0) {
                float px = -rx[parent], py = -ry[parent], pz = -rz[parent], pw = rw[parent];
                float cx = rx[i], cy = ry[i], cz = rz[i], cw = rw[i];
                rw[i] = pw * cw - px * cx - py * cy - pz * cz;
                rx[i] = pw * cx + px * cw + py * cz - pz * cy;
                ry[i] = pw * cy - px * cz + py * cw + pz * cx;
                rz[i] = pw * cz + px * cy - py * cx + pz * cw;
            }
        }
    }

    /** {@code dest.rotation = a.rotation * b.rotation}, all three by joint index on this pose. */
    private void composeInto(int dest, int a, int b) {
        float ax = rx[a], ay = ry[a], az = rz[a], aw = rw[a];
        float bx = rx[b], by = ry[b], bz = rz[b], bw = rw[b];
        rw[dest] = aw * bw - ax * bx - ay * by - az * bz;
        rx[dest] = aw * bx + ax * bw + ay * bz - az * by;
        ry[dest] = aw * by - ax * bz + ay * bw + az * bx;
        rz[dest] = aw * bz + ax * by - ay * bx + az * bw;
    }

    private void requireRig(Skeleton skeleton) {
        if (skeleton.jointCount() != size) {
            throw new IllegalArgumentException("rig has " + skeleton.jointCount() + " joints, pose has " + size);
        }
    }

    public void setTranslation(int joint, float x, float y, float z) {
        tx[joint] = x;
        ty[joint] = y;
        tz[joint] = z;
    }

    /** Stores the rotation as-is; callers are responsible for passing normalized quaternions. */
    public void setRotation(int joint, float x, float y, float z, float w) {
        rx[joint] = x;
        ry[joint] = y;
        rz[joint] = z;
        rw[joint] = w;
    }

    public void setScale(int joint, float x, float y, float z) {
        sx[joint] = x;
        sy[joint] = y;
        sz[joint] = z;
    }

    public Vector3f getTranslation(int joint, Vector3f dest) {
        return dest.set(tx[joint], ty[joint], tz[joint]);
    }

    public Quaternionf getRotation(int joint, Quaternionf dest) {
        return dest.set(rx[joint], ry[joint], rz[joint], rw[joint]);
    }

    public Vector3f getScale(int joint, Vector3f dest) {
        return dest.set(sx[joint], sy[joint], sz[joint]);
    }

    // raw channel access for tight loops (ModelPose, blending)
    public float tx(int i) {
        return tx[i];
    }

    public float ty(int i) {
        return ty[i];
    }

    public float tz(int i) {
        return tz[i];
    }

    public float rx(int i) {
        return rx[i];
    }

    public float ry(int i) {
        return ry[i];
    }

    public float rz(int i) {
        return rz[i];
    }

    public float rw(int i) {
        return rw[i];
    }

    public float sx(int i) {
        return sx[i];
    }

    public float sy(int i) {
        return sy[i];
    }

    public float sz(int i) {
        return sz[i];
    }
}

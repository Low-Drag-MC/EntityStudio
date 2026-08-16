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
        tx = new float[size]; ty = new float[size]; tz = new float[size];
        rx = new float[size]; ry = new float[size]; rz = new float[size]; rw = new float[size];
        sx = new float[size]; sy = new float[size]; sz = new float[size];
        identity();
    }

    public int size() {
        return size;
    }

    /** Resets every joint to identity (no translation, identity rotation, unit scale). */
    public void identity() {
        for (int i = 0; i < size; i++) {
            tx[i] = 0; ty[i] = 0; tz[i] = 0;
            rx[i] = 0; ry[i] = 0; rz[i] = 0; rw[i] = 1;
            sx[i] = 1; sy[i] = 1; sz[i] = 1;
        }
    }

    public void copyFrom(LocalPose other) {
        if (other.size != size) throw new IllegalArgumentException("pose size mismatch: " + other.size + " != " + size);
        System.arraycopy(other.tx, 0, tx, 0, size); System.arraycopy(other.ty, 0, ty, 0, size);
        System.arraycopy(other.tz, 0, tz, 0, size);
        System.arraycopy(other.rx, 0, rx, 0, size); System.arraycopy(other.ry, 0, ry, 0, size);
        System.arraycopy(other.rz, 0, rz, 0, size); System.arraycopy(other.rw, 0, rw, 0, size);
        System.arraycopy(other.sx, 0, sx, 0, size); System.arraycopy(other.sy, 0, sy, 0, size);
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
        if (weights.length != size) throw new IllegalArgumentException("weights length " + weights.length + " != pose size " + size);
        for (int i = 0; i < size; i++) {
            float w = weights[i];
            if (w > 0f) {
                blendJoint(other, i, w);
            }
        }
    }

    private void blendJoint(LocalPose o, int i, float t) {
        tx[i] += (o.tx[i] - tx[i]) * t; ty[i] += (o.ty[i] - ty[i]) * t; tz[i] += (o.tz[i] - tz[i]) * t;
        float ox = o.rx[i], oy = o.ry[i], oz = o.rz[i], ow = o.rw[i];
        float dot = rx[i] * ox + ry[i] * oy + rz[i] * oz + rw[i] * ow;
        if (dot < 0f) {
            ox = -ox; oy = -oy; oz = -oz; ow = -ow;
        }
        float qx = rx[i] + (ox - rx[i]) * t;
        float qy = ry[i] + (oy - ry[i]) * t;
        float qz = rz[i] + (oz - rz[i]) * t;
        float qw = rw[i] + (ow - rw[i]) * t;
        float len2 = qx * qx + qy * qy + qz * qz + qw * qw;
        if (len2 < 1e-12f) {
            qx = 0; qy = 0; qz = 0; qw = 1;
        } else {
            float inv = 1f / (float) Math.sqrt(len2);
            qx *= inv; qy *= inv; qz *= inv; qw *= inv;
        }
        rx[i] = qx; ry[i] = qy; rz[i] = qz; rw[i] = qw;
        sx[i] += (o.sx[i] - sx[i]) * t; sy[i] += (o.sy[i] - sy[i]) * t; sz[i] += (o.sz[i] - sz[i]) * t;
    }

    public void setTranslation(int joint, float x, float y, float z) {
        tx[joint] = x; ty[joint] = y; tz[joint] = z;
    }

    /** Stores the rotation as-is; callers are responsible for passing normalized quaternions. */
    public void setRotation(int joint, float x, float y, float z, float w) {
        rx[joint] = x; ry[joint] = y; rz[joint] = z; rw[joint] = w;
    }

    public void setScale(int joint, float x, float y, float z) {
        sx[joint] = x; sy[joint] = y; sz[joint] = z;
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
    public float tx(int i) { return tx[i]; }
    public float ty(int i) { return ty[i]; }
    public float tz(int i) { return tz[i]; }
    public float rx(int i) { return rx[i]; }
    public float ry(int i) { return ry[i]; }
    public float rz(int i) { return rz[i]; }
    public float rw(int i) { return rw[i]; }
    public float sx(int i) { return sx[i]; }
    public float sy(int i) { return sy[i]; }
    public float sz(int i) { return sz[i]; }
}

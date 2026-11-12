package com.lowdragmc.entitystudio.core.ik;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>A translation, a rotation and a scale</b> — Unreal's {@code FTransform}, for the controls
 * that compose, invert and blend transforms rather than multiply matrices (Foot Placement keeps a
 * dozen of these per leg between frames).
 *
 * <p>Column convention throughout, the same as the pose's matrices: {@link #mul(Trs, Trs)} with
 * {@code (a, b)} applies {@code b} first, which is Unreal's {@code b * a}. The composition is
 * Unreal's {@code FTransform::Multiply}, exact for uniform scales and the usual approximation
 * otherwise; the inverse is its {@code Inverse}, the blend its {@code Blend} (a lerp of the
 * translation and the scale, a normalised lerp of the rotation, and a copy at either end).
 *
 * <p>Mutable and reused; nothing here allocates after construction. Every operation reads its
 * arguments before it writes, so {@code this} may be passed as any of them.
 */
public final class Trs {

    /** Unreal's {@code ZERO_ANIMWEIGHT_THRESH}: an alpha this close to 0 or 1 is a copy. */
    public static final float ZERO_ANIMWEIGHT_THRESH = 0.00001f;

    private static final float SMALL = 1e-8f;

    public final Vector3f translation = new Vector3f();
    public final Quaternionf rotation = new Quaternionf();
    public final Vector3f scale = new Vector3f(1f, 1f, 1f);

    public Trs identity() {
        translation.set(0f, 0f, 0f);
        rotation.identity();
        scale.set(1f, 1f, 1f);
        return this;
    }

    public Trs set(Trs other) {
        translation.set(other.translation);
        rotation.set(other.rotation);
        scale.set(other.scale);
        return this;
    }

    /** From an affine matrix: the translation, the rotation normalised out of it, and the scale. */
    public Trs set(Matrix4fc m) {
        m.getTranslation(translation);
        m.getUnnormalizedRotation(rotation).normalize();
        m.getScale(scale);
        return this;
    }

    public Trs set(Vector3fc t, Quaternionf q) {
        translation.set(t);
        rotation.set(q);
        scale.set(1f, 1f, 1f);
        return this;
    }

    public Matrix4f toMatrix(Matrix4f dest) {
        return dest.translationRotateScale(translation, rotation, scale);
    }

    /** {@code this = a ∘ b}: {@code b} applied first. */
    public Trs mul(Trs a, Trs b) {
        // Unreal's Multiply(Out, A=b, B=a): T = B.Q.Rotate(B.S * A.T) + B.T ; Q = B.Q * A.Q ; S = A.S * B.S
        float ax = a.rotation.x;
        float ay = a.rotation.y;
        float az = a.rotation.z;
        float aw = a.rotation.w;
        float bx = b.rotation.x;
        float by = b.rotation.y;
        float bz = b.rotation.z;
        float bw = b.rotation.w;
        float atx = a.translation.x;
        float aty = a.translation.y;
        float atz = a.translation.z;
        float asx = a.scale.x;
        float asy = a.scale.y;
        float asz = a.scale.z;
        float sx = asx * b.scale.x;
        float sy = asy * b.scale.y;
        float sz = asz * b.scale.z;
        float tx = asx * b.translation.x;
        float ty = asy * b.translation.y;
        float tz = asz * b.translation.z;
        // (tx, ty, tz) rotated by a.rotation: q v q*
        float px = aw * tx + ay * tz - az * ty;
        float py = aw * ty + az * tx - ax * tz;
        float pz = aw * tz + ax * ty - ay * tx;
        float pw = -ax * tx - ay * ty - az * tz;
        float ox = px * aw - pw * ax - py * az + pz * ay;
        float oy = py * aw - pw * ay - pz * ax + px * az;
        float oz = pz * aw - pw * az - px * ay + py * ax;
        // q = a × b
        float qx = aw * bx + ax * bw + ay * bz - az * by;
        float qy = aw * by - ax * bz + ay * bw + az * bx;
        float qz = aw * bz + ax * by - ay * bx + az * bw;
        float qw = aw * bw - ax * bx - ay * by - az * bz;
        rotation.set(qx, qy, qz, qw).normalize();
        translation.set(ox + atx, oy + aty, oz + atz);
        scale.set(sx, sy, sz);
        return this;
    }

    /**
     * {@code this = source⁻¹} — Unreal's {@code FTransform::Inverse}:
     * {@code InvTranslation = InvRotation * (InvScale3D * -Translation)}
     * ({@code TransformNonVectorized.h:309}), which is <b>scale first, then rotation</b>.
     *
     * <p>⚠️ Under a non-uniform scale that is not the exact inverse of this transform — applying it
     * gives {@code R⁻¹(S⁻¹(q - T))} where the true inverse is {@code S⁻¹(R⁻¹(q - T))} — and Unreal
     * has the same gap, for the same reason: its transform composition is not closed over a rotated
     * non-uniform scale either. Copied as it stands rather than corrected, so a rig behaves here the
     * way the same rig behaves in Unreal. Every bone in this project's rigs is uniformly scaled,
     * where the two agree exactly.
     */
    public Trs invert(Trs source) {
        float isx = safeReciprocal(source.scale.x);
        float isy = safeReciprocal(source.scale.y);
        float isz = safeReciprocal(source.scale.z);
        rotation.set(source.rotation).conjugate();
        translation.set(-source.translation.x * isx, -source.translation.y * isy, -source.translation.z * isz);
        rotation.transform(translation);
        scale.set(isx, isy, isz);
        return this;
    }

    /** {@code this = parent⁻¹ ∘ child}: {@code child} in {@code parent}'s frame — Unreal's {@code child.GetRelativeTransform(parent)}. */
    public Trs relative(Trs child, Trs parent, Trs scratch) {
        scratch.invert(parent);
        return mul(scratch, child);
    }

    public Vector3f transformPosition(Vector3f p) {
        p.mul(scale);
        rotation.transform(p);
        return p.add(translation);
    }

    /** The rotation only — Unreal's {@code TransformVectorNoScale}. */
    public Vector3f transformDirection(Vector3f v) {
        return rotation.transform(v);
    }

    /** The inverse rotation only — Unreal's {@code InverseTransformVectorNoScale}. */
    public Vector3f inverseTransformDirection(Vector3f v) {
        return rotation.transformInverse(v);
    }

    public Vector3f inverseTransformPosition(Vector3f p) {
        p.sub(translation);
        rotation.transformInverse(p);
        return p.mul(safeReciprocal(scale.x), safeReciprocal(scale.y), safeReciprocal(scale.z));
    }

    /**
     * Unreal's {@code Blend(a, b, alpha)}: {@code a} at 0, {@code b} at 1, a lerp between with the
     * rotation normalised — and a plain copy within {@link #ZERO_ANIMWEIGHT_THRESH} of either end.
     */
    public Trs blend(Trs a, Trs b, float alpha) {
        if (alpha <= ZERO_ANIMWEIGHT_THRESH) {
            return set(a);
        }
        if (alpha >= 1f - ZERO_ANIMWEIGHT_THRESH) {
            return set(b);
        }
        float wa = 1f - alpha;
        float tx = a.translation.x * wa + b.translation.x * alpha;
        float ty = a.translation.y * wa + b.translation.y * alpha;
        float tz = a.translation.z * wa + b.translation.z * alpha;
        float sx = a.scale.x * wa + b.scale.x * alpha;
        float sy = a.scale.y * wa + b.scale.y * alpha;
        float sz = a.scale.z * wa + b.scale.z * alpha;
        // FQuat::FastLerp: a lerp of the components on the shorter arc, then normalised
        float dot = a.rotation.dot(b.rotation);
        float bias = dot >= 0f ? alpha : -alpha;
        float qx = b.rotation.x * bias + a.rotation.x * wa;
        float qy = b.rotation.y * bias + a.rotation.y * wa;
        float qz = b.rotation.z * bias + a.rotation.z * wa;
        float qw = b.rotation.w * bias + a.rotation.w * wa;
        translation.set(tx, ty, tz);
        scale.set(sx, sy, sz);
        rotation.set(qx, qy, qz, qw).normalize();
        return this;
    }

    private static float safeReciprocal(float s) {
        return Math.abs(s) <= SMALL ? 0f : 1f / s;
    }

    @Override
    public String toString() {
        return "Trs[t=" + translation + ", r=" + rotation + ", s=" + scale + "]";
    }
}

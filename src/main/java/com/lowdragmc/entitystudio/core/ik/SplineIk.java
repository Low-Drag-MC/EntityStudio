package com.lowdragmc.entitystudio.core.ik;

import com.lowdragmc.entitystudio.core.animgraph.control.BoneAxis;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Spline IK</b> — Unreal's {@code AnimationCore::SolveSplineIK}
 * ({@code AnimationCore/Private/SplineIK.cpp}), the solver under {@code FAnimNode_SplineIK}.
 *
 * <p>The other kind of chain solver entirely. FABRIK and CCDIK reach for a <b>point</b>; this one
 * lays the chain along a <b>curve</b> — a spine that bends, a snake, a rope, a tentacle whose whole
 * shape is authored rather than aimed. There is no effector at all.
 *
 * <p>Each bone is placed by <b>walking the curve its own length</b> from the previous one
 * ({@link Spline#findParamAtFirstSphereIntersection}), so every bone keeps the length the rig gave
 * it however hard the curve bends — the whole reason the arc-length table exists. Then each bone is
 * turned so that its axis points at the next one, with the twist and roll laid on top.
 *
 * <p>⚠️ <b>The chain is replaced, not bent.</b> The curve is built from the <b>bind pose</b> plus
 * the author's control points; the incoming animation is read only for which way each bone's axis
 * currently points (the direction correction). A Spline IK node at full alpha overrides whatever
 * the animation was doing with this chain.
 */
public final class SplineIk {

    private SplineIk() {}

    /** The twist at a point along the curve, 0..1 — Unreal's {@code FFloatMapping}. */
    public interface Twist {
        float at(float alpha);
    }

    /**
     * Places and turns every bone of the chain.
     *
     * @param sourceRotation  each bone's rotation as the animation has it, component space — read
     *                        only for the direction its axis points in
     * @param position        the curve, already built
     * @param rotationKeys    one rotation per control point, interpolated linearly along the curve
     * @param scaleKeys       one scale per control point
     * @param boneLengths     each bone's distance from the previous one in the bind pose; index 0 is 0
     * @param offsetRotations the bind-pose correction per bone (see the node)
     * @param out             filled with the solved component-space transforms
     */
    public static void solve(
            Quaternionf[] sourceRotation,
            Spline position,
            Quaternionf[] rotationKeys,
            Vector3f[] scaleKeys,
            Twist twist,
            float roll,
            float stretch,
            float offset,
            BoneAxis boneAxis,
            Quaternionf[] offsetRotations,
            float[] boneLengths,
            float originalSplineLength,
            int boneCount,
            Trs[] out,
            Scratch s) {
        float totalLength = position.length();
        float totalAlpha = position.totalParam();
        // Unreal's TotalStretchRatio: at stretch 0 the bones keep their authored lengths and the
        // chain simply does not reach the end of a longer curve; at 1 they are scaled so it does
        float stretchRatio = originalSplineLength <= 1e-6f
                ? 1f
                : (originalSplineLength + (totalLength - originalSplineLength) * stretch) / originalSplineLength;

        s.cursor[0] = 0;
        float initialAlpha = 0f;
        if (offset == 0f) {
            s.previous.set(position.point(0));
        } else {
            initialAlpha = position.findParamAtFirstSphereIntersection(position.point(0), offset, s.cursor);
            position.eval(initialAlpha, s.previous);
        }

        for (int i = 0; i < boneCount; i++) {
            float step = boneLengths[i] * stretchRatio;
            if (i == 0) {
                s.alphas[i] = initialAlpha;
            } else if (step <= 1e-6f) {
                // ⚠️ A zero-length bone — one sitting exactly on its parent, which rigs have for
                // twist and attachment helpers. Walking the curve zero distance is a sphere of no
                // radius, and the search finds no crossing and hands back the END of the curve:
                // Unreal's code has the same hole, and one helper bone in a spine sends the rest of
                // the chain to the tail. It stays where its parent is, which is where it is.
                s.alphas[i] = s.alphas[i - 1];
            } else {
                s.alphas[i] = position.findParamAtFirstSphereIntersection(s.previous, step, s.cursor);
            }
            position.eval(s.alphas[i], out[i].translation);
            evalKeys(scaleKeys, s.alphas[i], out[i].scale);
            s.previous.set(out[i].translation);
        }

        for (int i = 0; i < boneCount; i++) {
            evalKeys(rotationKeys, s.alphas[i], s.splineRotation);
            // ⚠️⚠️ Divided ONCE, deliberately. Unreal divides twice: the solver passes
            // `SplineAlphas[i] / TotalSplineAlpha` (SplineIK.cpp:60) and `GetTwist` then does
            // `SetAlpha(InAlpha / TotalSplineAlpha)` again (AnimNode_SplineIK.cpp:402, the second
            // divisor arriving as the delegate's bound payload). The twist therefore never reaches
            // its authored end value, and misses by MORE the longer the chain is — a six-bone
            // spine told to twist 90° twists 18°, a eleven-bone one twists 9°. Doc 36 §4.
            float totalRoll = roll + (totalAlpha <= 1e-6f ? 0f : twist.at(s.alphas[i] / totalAlpha));
            rollAbout(boneAxis, totalRoll, s.rollRotation);

            s.direction.identity();
            s.offsetRotation.identity();
            if (i < boneCount - 1) {
                s.newDir.set(out[i + 1].translation).sub(out[i].translation);
                if (IkMath.safeNormalize(s.newDir)) {
                    // the axis that bone currently points along — Unreal's GetUnitAxis(BoneAxis)
                    boneAxis.of(sourceRotation[i + 1], s.currentDir);
                    if (IkMath.safeNormalize(s.currentDir)) {
                        IkMath.findBetweenNormals(s.currentDir, s.newDir, s.direction);
                    }
                }
                s.offsetRotation.set(offsetRotations[i + 1]);
            }
            out[i].rotation
                    .set(s.rollRotation)
                    .mul(s.direction)
                    .mul(s.offsetRotation)
                    .mul(s.splineRotation)
                    .normalize();
        }
    }

    /**
     * The twist about the bone's own axis.
     *
     * <p>⚠️⚠️⚠️ <b>Deliberately not Unreal's mapping.</b> Unreal builds this as
     * {@code FRotator(axis == Y ? roll : 0, axis == X ? roll : 0, axis == Z ? roll : 0)} — whose
     * three arguments are Pitch (about Y), Yaw (about Z) and Roll (about X). So its X axis twists
     * about <b>Z</b> and its Z axis twists about <b>X</b>: the two are swapped, and only the Y case
     * is right. A twist that turns about an axis the bone does not point along does not twist the
     * chain, it bends it sideways — visible the moment a Twist Start/End is set on a chain whose
     * bones run down X or Z, which is most rigs. We turn about the axis the bones actually point
     * along; doc 36 §4 records it.
     */
    private static void rollAbout(BoneAxis axis, float degrees, Quaternionf dest) {
        float radians = (float) Math.toRadians(degrees);
        switch (axis) {
            case X -> dest.rotationX(radians);
            case Y -> dest.rotationY(radians);
            case Z -> dest.rotationZ(radians);
            default -> dest.identity();
        }
    }

    /** A key per control point, read at a curve parameter — Unreal's {@code CIM_Linear} keys. */
    private static void evalKeys(Quaternionf[] keys, float alpha, Quaternionf dest) {
        int last = keys.length - 1;
        if (last < 0) {
            dest.identity();
            return;
        }
        if (alpha <= 0f || last == 0) {
            dest.set(keys[0]);
            return;
        }
        if (alpha >= last) {
            dest.set(keys[last]);
            return;
        }
        int key = (int) alpha;
        dest.set(keys[key]).slerp(keys[key + 1], alpha - key).normalize();
    }

    private static void evalKeys(Vector3f[] keys, float alpha, Vector3f dest) {
        int last = keys.length - 1;
        if (last < 0) {
            dest.set(1f, 1f, 1f);
            return;
        }
        if (alpha <= 0f || last == 0) {
            dest.set(keys[0]);
            return;
        }
        if (alpha >= last) {
            dest.set(keys[last]);
            return;
        }
        int key = (int) alpha;
        dest.set(keys[key]).lerp(keys[key + 1], alpha - key);
    }

    /** Borrowed working values — this runs per chain, per frame, on a worker. */
    public static final class Scratch {
        final int[] cursor = new int[1];
        final Vector3f previous = new Vector3f();
        final Vector3f newDir = new Vector3f();
        final Vector3f currentDir = new Vector3f();
        final Quaternionf splineRotation = new Quaternionf();
        final Quaternionf rollRotation = new Quaternionf();
        final Quaternionf direction = new Quaternionf();
        final Quaternionf offsetRotation = new Quaternionf();
        float[] alphas = new float[0];

        /** Sized once per chain length. */
        public void size(int boneCount) {
            if (alphas.length < boneCount) {
                alphas = new float[boneCount];
            }
        }
    }
}

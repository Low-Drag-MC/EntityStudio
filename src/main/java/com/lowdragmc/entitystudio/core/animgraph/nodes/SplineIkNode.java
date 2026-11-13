package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.SplineControlPoint;
import com.lowdragmc.entitystudio.core.animgraph.control.SplineIkSettings;
import com.lowdragmc.entitystudio.core.ik.IkMath;
import com.lowdragmc.entitystudio.core.ik.Spline;
import com.lowdragmc.entitystudio.core.ik.SplineIk;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Spline IK — Unreal's {@code FAnimNode_SplineIK}: a run of bones laid along a curve the author shapes with handles.
 * FABRIK, CCDIK and Two Bone IK reach for a point; this reaches for a shape. A spine that arches, a snake, a rope
 * bridge, a tentacle whose curl is authored rather than aimed.
 *
 * <p>The curve is the bind pose plus the handles: at bind time the chain's rest positions become the control points,
 * and each {@link SplineControlPoint} offsets one of them. All handles at zero leave the chain where the rig has it, so
 * a freshly added node does nothing until something is dragged and is safe to drop into a working graph.
 *
 * <p>Each bone walks the curve by its own length rather than an even share of the parameter, so the bones cannot
 * stretch as the curve bends; {@code Stretch} deliberately lets them, and at 0 a chain does not reach the end of a
 * curve longer than it.
 *
 * <p>At full alpha this replaces the animation on its chain: the incoming pose is read only for which way each bone's
 * axis currently points, so the solve can turn it onto the curve.
 */
public final class SplineIkNode extends SkeletalControlNode<SplineIkNode.Bound> {

    private final String startBone;
    private final String endBone;
    private final SplineIkSettings settings;
    private final List<SplineControlPoint> controlPoints;

    public SplineIkNode(
            Links links,
            String startBone,
            String endBone,
            SplineIkSettings settings,
            SettingsPins pins,
            List<SplineControlPoint> controlPoints,
            int stateSlot) {
        super(links, settings, pins, stateSlot);
        this.startBone = startBone;
        this.endBone = endBone;
        this.settings = settings;
        this.controlPoints = List.copyOf(controlPoints);
    }

    public static final class Bound extends State {
        int[] bones = new int[0];
        int boneCount;
        /** Each bone's distance from the previous one in the bind pose; index 0 is 0. */
        float[] boneLengths = new float[0];
        /**
         * Per bone, the turn from "pointing at the previous bone" to "pointing along its own axis", measured in the
         * bind pose — Unreal's {@code CachedOffsetRotations}. Without it a rig whose bones do not point exactly down
         * the chosen axis comes out twisted by that difference.
         */
        Quaternionf[] offsetRotations = new Quaternionf[0];
        /**
         * The bones' own bind transforms, component space, one per bone. Not the same length as the curve's points
         * ({@link #pointBindPosition}): with {@code autoCalculateSpline} off there are {@code pointCount} points and
         * any number of bones, and the names keep the two indices apart.
         */
        Vector3f[] boneBindPosition = new Vector3f[0];

        Quaternionf[] boneBindRotation = new Quaternionf[0];
        Vector3f[] boneBindScale = new Vector3f[0];
        int pointCount;
        float originalSplineLength;

        final Spline spline = new Spline();
        final SplineIk.Scratch scratch = new SplineIk.Scratch();
        Quaternionf[] rotationKeys = new Quaternionf[0];
        Vector3f[] scaleKeys = new Vector3f[0];
        Quaternionf[] sourceRotation = new Quaternionf[0];
        Trs[] solved = new Trs[0];
        boolean solvedThisFrame;

        final Matrix4f matrix = new Matrix4f();
        final Matrix4f scratchMatrix = new Matrix4f();
        final Vector3f vector = new Vector3f();
        final Vector3f other = new Vector3f();
        final Quaternionf quaternion = new Quaternionf();

        Bound(int jointCount) {
            super(jointCount);
        }

        void size(int count) {
            if (bones.length >= count) {
                return;
            }
            bones = new int[count];
            boneLengths = new float[count];
            offsetRotations = new Quaternionf[count];
            boneBindPosition = new Vector3f[count];
            boneBindRotation = new Quaternionf[count];
            boneBindScale = new Vector3f[count];
            sourceRotation = new Quaternionf[count];
            solved = new Trs[count];
            for (int i = 0; i < count; i++) {
                offsetRotations[i] = new Quaternionf();
                boneBindPosition[i] = new Vector3f();
                boneBindRotation[i] = new Quaternionf();
                boneBindScale[i] = new Vector3f(1f);
                sourceRotation[i] = new Quaternionf();
                solved[i] = new Trs();
            }
        }

        /** The curve's own arrays, as long as the point count, not the bone count. */
        void sizePoints(int count) {
            if (rotationKeys.length >= count && pointBindPosition.length >= count) {
                return;
            }
            rotationKeys = new Quaternionf[count];
            scaleKeys = new Vector3f[count];
            pointBindPosition = new Vector3f[count];
            pointBindRotation = new Quaternionf[count];
            pointBindScale = new Vector3f[count];
            for (int i = 0; i < count; i++) {
                rotationKeys[i] = new Quaternionf();
                scaleKeys[i] = new Vector3f(1f);
                pointBindPosition[i] = new Vector3f();
                pointBindRotation[i] = new Quaternionf();
                pointBindScale[i] = new Vector3f(1f);
            }
        }

        /**
         * The curve's control points as the bind pose gives them, before the handles move them: {@link #pointCount} of
         * them, which is not the bone count when the author asked for a different number of points.
         */
        Vector3f[] pointBindPosition = new Vector3f[0];

        Quaternionf[] pointBindRotation = new Quaternionf[0];
        Vector3f[] pointBindScale = new Vector3f[0];

        public int boneCount() {
            return boneCount;
        }

        public boolean hasSolved() {
            return solvedThisFrame;
        }

        /** The solved component-space position of the chain's {@code index}-th bone. */
        public Vector3f bonePosition(int index, Vector3f dest) {
            return dest.set(solved[index].translation);
        }

        /** The curve this node laid the chain along — for the gizmo. */
        public Spline spline() {
            return spline;
        }
    }

    @Override
    protected Bound newState(AnimGraphBinding binding) {
        return new Bound(binding.skeleton().jointCount());
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        super.reset(instance);
        state(instance).solvedThisFrame = false;
    }

    /**
     * Resolves the chain and measures everything the curve is built from, once, at bind time — Unreal's
     * {@code GatherBoneReferences} plus {@code BuildBoneSpline}: the bones from start to end, their bind lengths and
     * axis corrections, and the control points.
     */
    @Override
    protected void initializeBoneReferences(Skeleton skeleton, Bound state) {
        state.boneCount = 0;
        int start = startBone.isEmpty() ? -1 : skeleton.indexOf(startBone);
        int end = endBone.isEmpty() ? -1 : skeleton.indexOf(endBone);
        // 0 if the end is not below the start; 1 is a single bone, which has no curve to lie on
        int depth = skeleton.chainLength(end, start);
        if (depth < 2) {
            return;
        }
        state.size(depth);
        skeleton.fillChain(end, depth, state.bones);
        state.boneCount = depth;

        // the chain as the bind pose has it, in component space
        for (int i = 0; i < depth; i++) {
            skeleton.bindComponentTransform(state.bones[i], state.matrix, state.scratchMatrix);
            state.matrix.getTranslation(state.boneBindPosition[i]);
            state.matrix.getUnnormalizedRotation(state.boneBindRotation[i]).normalize();
            state.matrix.getScale(state.boneBindScale[i]);
        }
        state.boneLengths[0] = 0f;
        state.offsetRotations[0].identity();
        for (int i = 1; i < depth; i++) {
            state.vector.set(state.boneBindPosition[i]).sub(state.boneBindPosition[i - 1]);
            state.boneLengths[i] = state.vector.length();
            // Unreal's BoneOffsetRotation: from the direction of the bone to the axis it points along, so a rig whose
            // bones are not modelled down the chosen axis still comes out facing the way it was authored
            settings.boneAxis.of(state.boneBindRotation[i], state.other);
            if (IkMath.safeNormalize(state.vector) && IkMath.safeNormalize(state.other)) {
                IkMath.findBetweenNormals(state.vector, state.other, state.offsetRotations[i]);
            } else {
                state.offsetRotations[i].identity();
            }
        }

        buildControlPoints(state, depth);
    }

    /**
     * The curve's keys: one per bone ({@code autoCalculateSpline}), or {@code pointCount} sampled evenly along a curve
     * through the bones. The second is Unreal's two-step build, and gives a long chain a smooth shape with three
     * handles instead of twenty.
     */
    private void buildControlPoints(Bound state, int boneCount) {
        int wanted = settings.autoCalculateSpline ? boneCount : Math.max(2, settings.pointCount);
        state.sizePoints(wanted);
        if (settings.autoCalculateSpline || wanted == boneCount) {
            for (int i = 0; i < boneCount; i++) {
                state.pointBindPosition[i].set(state.boneBindPosition[i]);
                state.pointBindRotation[i].set(state.boneBindRotation[i]);
                state.pointBindScale[i].set(state.boneBindScale[i]);
            }
            state.pointCount = boneCount;
        } else {
            // a curve through the bones, sampled evenly
            state.spline.clear();
            for (int i = 0; i < boneCount; i++) {
                state.spline.add(state.boneBindPosition[i]);
            }
            state.spline.build();
            float last = state.spline.totalParam();
            for (int i = 0; i < wanted; i++) {
                float alpha = last * i / (wanted - 1);
                state.spline.eval(alpha, state.pointBindPosition[i]);
                int key = Math.min(boneCount - 1, (int) alpha);
                float within = alpha - key;
                state.pointBindRotation[i].set(state.boneBindRotation[key]);
                if (key + 1 < boneCount) {
                    state.pointBindRotation[i]
                            .slerp(state.boneBindRotation[key + 1], within)
                            .normalize();
                }
                state.pointBindScale[i].set(state.boneBindScale[key]);
                if (key + 1 < boneCount) {
                    state.pointBindScale[i].lerp(state.boneBindScale[key + 1], within);
                }
            }
            state.pointCount = wanted;
        }
        // and the length of the untouched curve, which Stretch is measured against
        state.spline.clear();
        for (int i = 0; i < state.pointCount; i++) {
            state.spline.add(state.pointBindPosition[i]);
        }
        state.spline.build();
        state.originalSplineLength = state.spline.length();
    }

    @Override
    protected boolean isValidToEvaluate(Skeleton skeleton, Bound state) {
        return state.boneCount >= 2 && state.pointCount >= 2;
    }

    @Override
    protected void evaluateSkeletalControl(
            AnimGraphInstance instance,
            Skeleton skeleton,
            Bound s,
            ModelPose model,
            LocalPose local,
            BoneTransforms out) {
        SplineIkSettings settings = settings(s);
        // the curve: the bind points, moved by whatever handles the author set
        s.spline.clear();
        for (int i = 0; i < s.pointCount; i++) {
            SplineControlPoint handle = i < controlPoints.size() ? controlPoints.get(i) : null;
            // the point's bind values, not bone i's: with autoCalculateSpline off the two arrays differ in length, and
            // the keys buildControlPoints sampled at bind time are why that path exists. Reading boneBindRotation[i]
            // gave point i bone i's rotation (on a five-bone tail with two points, the tip took bone 1's, not bone 4's)
            s.vector.set(s.pointBindPosition[i]);
            if (handle != null) {
                s.vector.add(handle.translation);
            }
            s.spline.add(s.vector);
            s.rotationKeys[i].set(s.pointBindRotation[i]);
            s.scaleKeys[i].set(s.pointBindScale[i]);
            if (handle != null) {
                s.quaternion.rotationXYZ(
                        (float) Math.toRadians(handle.rotation.x), (float) Math.toRadians(handle.rotation.y), (float)
                                Math.toRadians(handle.rotation.z));
                s.quaternion.mul(s.rotationKeys[i], s.rotationKeys[i]);
                s.rotationKeys[i].normalize();
                s.scaleKeys[i].mul(handle.scale);
            }
        }
        s.spline.build();

        for (int i = 0; i < s.boneCount; i++) {
            model.matrix(s.bones[i])
                    .getUnnormalizedRotation(s.sourceRotation[i])
                    .normalize();
        }
        s.scratch.size(s.boneCount);

        float twistStart = settings.twistStart;
        float twistEnd = settings.twistEnd;
        SplineIk.solve(
                s.sourceRotation,
                s.spline,
                s.rotationKeys,
                s.scaleKeys,
                alpha -> twistStart
                        + (twistEnd - twistStart) * settings.twistBlend.apply(alpha, settings.twistBlendCurve),
                settings.roll,
                settings.stretch,
                settings.offset,
                settings.boneAxis,
                s.offsetRotations,
                s.boneLengths,
                s.originalSplineLength,
                s.boneCount,
                s.solved,
                s.scratch);
        s.solvedThisFrame = true;

        for (int i = 0; i < s.boneCount; i++) {
            out.add(s.bones[i])
                    .translationRotateScale(s.solved[i].translation, s.solved[i].rotation, s.solved[i].scale);
        }
    }

    public String startBone() {
        return startBone;
    }

    public String endBone() {
        return endBone;
    }

    public SplineIkSettings settings() {
        return settings;
    }

    public Bound bound(AnimGraphInstance instance) {
        return state(instance);
    }
}

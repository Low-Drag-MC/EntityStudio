package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneReference;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.InputScaleBiasClamp;
import com.lowdragmc.entitystudio.core.animgraph.control.PelvisPullDownSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.StrideWarpingFootDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.StrideWarpingSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.WarpingEvaluationMode;
import com.lowdragmc.entitystudio.core.ik.IkMath;
import com.lowdragmc.entitystudio.core.ik.Rk4Spring;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>Unreal's {@code FAnimNode_StrideWarping}</b> ({@code AnimNode_StrideWarping.cpp}), the
 * AnimationWarping plugin node that makes a walk cycle cover the ground the body actually covers.
 *
 * <p>Each IK foot is pushed away from, or pulled towards, a line dropped from its own thigh onto the
 * floor, along the direction of travel, by one scale factor; the pelvis is then pulled towards the
 * feet so the legs still reach, and each thigh is turned to follow its foot so the leg keeps its
 * shape. What comes out is the same cadence over a longer or shorter stride — as opposed to raising
 * the play rate, which changes the cadence and reads as a scurry.
 *
 * <p>Where the scale comes from is {@link StrideWarpingSettings#mode}:
 * <ul>
 *   <li><b>Manual</b> — the {@code strideScale} pin, from a curve or a variable.</li>
 *   <li><b>Graph</b> — the {@code locomotionSpeed} pin over the animation's own root motion speed,
 *       along the direction that root motion went (the direction pin is overridden, as Unreal's
 *       {@code AnimNode_StrideWarping.cpp:116-122} does), and the warped root motion is written back
 *       so whatever consumes it downstream sees the stride that was actually taken. The root motion
 *       is there under every {@code RootMotionMode}, the default Montages Only included: the players
 *       hand it to the graph whether or not the owner takes it, as Unreal samples it into the pose's
 *       attributes for every sequence that has it.</li>
 * </ul>
 *
 * <p>⚠️ Graph mode divides by root motion, so a clip authored in place has nothing to divide by:
 * under {@link StrideWarpingSettings#minRootMotionSpeedThreshold} the scale snaps back to 1, and
 * with {@link StrideWarpingSettings#disableIfMissingRootMotion} the node does nothing at all. The
 * hf_man and spider walks are authored in place, so they use Manual mode with a scale the graph
 * computes (body speed over the clip's authored speed) — doc 36 §9.7. The snow sword's walks travel,
 * and use Graph mode.
 *
 * <p>Deviations from Unreal, all recorded in doc 36 §4: no debug draw (the gizmo draws it instead);
 * no actor-space vectors ({@code WarpingVectorMode}); the IK foot root bone is optional.
 */
public final class StrideWarpingNode extends SkeletalControlNode<StrideWarpingNode.Bound> {

    /** The rig's own forward, for a stride direction that was authored as zero. */
    private static final Vector3fc FORWARD_CS = new Vector3f(0f, 0f, -1f);

    private static final Vector3fc UP_CS = new Vector3f(0f, 1f, 0f);
    private static final Vector3fc DOWN_CS = new Vector3f(0f, -1f, 0f);
    private static final float DELTA = 0.00001f;

    private final StrideWarpingSettings settings;
    private final List<StrideWarpingFootDefinition> feet;
    private final VectorPin strideDirection;
    private final ValuePin strideScale;
    private final ValuePin locomotionSpeed;

    public StrideWarpingNode(
            Links links,
            StrideWarpingSettings settings,
            SettingsPins pins,
            List<StrideWarpingFootDefinition> feet,
            VectorPin strideDirection,
            ValuePin strideScale,
            ValuePin locomotionSpeed,
            int stateSlot) {
        super(links, settings, pins, stateSlot);
        this.settings = settings;
        this.feet = List.copyOf(feet);
        this.strideDirection = strideDirection;
        this.strideScale = strideScale;
        this.locomotionSpeed = locomotionSpeed;
    }

    /** One foot, resolved and remembered — Unreal's {@code FStrideWarpingFootData}. */
    public static final class Foot {
        final StrideWarpingFootDefinition definition;
        final BoneReference ikFoot = new BoneReference();
        final BoneReference fkFoot = new BoneReference();
        final BoneReference thigh = new BoneReference();
        boolean valid;
        /** The IK foot as the animation had it, then as this node warped it. */
        final Trs ikFootCS = new Trs();

        final Vector3f fkFootCS = new Vector3f();
        final Vector3f thighCS = new Vector3f();
        float fkDistanceToPelvis;

        Foot(StrideWarpingFootDefinition definition) {
            this.definition = definition;
        }

        public StrideWarpingFootDefinition definition() {
            return definition;
        }

        public boolean isValid() {
            return valid;
        }

        /** Where this node put the IK foot, in the rig's space. */
        public Vector3f warpedFoot(Vector3f dest) {
            return dest.set(ikFootCS.translation);
        }
    }

    public static final class Bound extends State {
        final BoneReference pelvis = new BoneReference();
        final BoneReference ikRoot = new BoneReference();
        final Foot[] feet;
        final InputScaleBiasClamp.State strideScaleState = new InputScaleBiasClamp.State();
        final Rk4Spring pelvisSpring = new Rk4Spring();
        float cachedDeltaTime;
        final float[] rootMotion = new float[4];

        /** Readouts, for the gizmo and the tests. */
        float actualStrideScale = 1f;

        final Vector3f strideDirectionCS = new Vector3f(FORWARD_CS);
        /** Last frame's {@link #strideDirectionCS} — Unreal's {@code PreviousStrideDirection}. */
        final Vector3f previousStrideDirectionCS = new Vector3f(FORWARD_CS);

        final Vector3f pelvisOffset = new Vector3f();
        boolean warped;

        // scratch
        final Trs componentToWorld = new Trs();
        final Trs ikRootCS = new Trs();
        final Trs pelvisCS = new Trs();
        final Trs t0 = new Trs();
        final Vector3f floorNormalCS = new Vector3f();
        final Vector3f gravityCS = new Vector3f();
        final Vector3f v0 = new Vector3f();
        final Vector3f v1 = new Vector3f();
        final Vector3f v2 = new Vector3f();
        final Vector3f v3 = new Vector3f();
        final Vector3f v4 = new Vector3f();
        final Vector3f adjustedPelvis = new Vector3f();
        final Vector3f deltaAdjustment = new Vector3f();
        final Vector3f prevDelta = new Vector3f();
        final Vector3f preAdjustment = new Vector3f();
        final Quaternionf q0 = new Quaternionf();
        final Quaternionf q1 = new Quaternionf();
        final Matrix4f m0 = new Matrix4f();

        Bound(int jointCount, List<StrideWarpingFootDefinition> definitions) {
            super(jointCount);
            feet = new Foot[definitions.size()];
            for (int i = 0; i < feet.length; i++) {
                feet[i] = new Foot(definitions.get(i));
            }
        }

        public Foot foot(int index) {
            return feet[index];
        }

        public int footCount() {
            return feet.length;
        }

        /** The scale the node settled on this frame, after the clamp and the interpolation. */
        public float strideScale() {
            return actualStrideScale;
        }

        /** Whether anything was warped this frame at all. */
        public boolean didWarp() {
            return warped;
        }

        public Vector3f strideDirection(Vector3f dest) {
            return dest.set(strideDirectionCS);
        }

        /** How far the pull-down moved the pelvis from where the animation had it. */
        public Vector3f pelvisOffset(Vector3f dest) {
            return dest.set(pelvisOffset);
        }
    }

    // ---- the hooks

    @Override
    protected Bound newState(AnimGraphBinding binding) {
        return new Bound(binding.skeleton().jointCount(), feet);
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        super.reset(instance);
        resetRuntimeData(state(instance));
    }

    private static void resetRuntimeData(Bound s) {
        s.pelvisSpring.reset();
        s.strideScaleState.reinitialize();
        s.actualStrideScale = 1f;
        // Unreal's ActualStrideDirection = ForwardVector (AnimNode_StrideWarping.cpp:56)
        s.strideDirectionCS.set(FORWARD_CS);
        s.pelvisOffset.set(0f, 0f, 0f);
        s.warped = false;
    }

    @Override
    protected void initializeBoneReferences(Skeleton skeleton, Bound s) {
        s.pelvis.initialize(skeleton, settings.pelvisBone.name());
        s.ikRoot.initialize(skeleton, settings.ikFootRootBone.name());
        for (Foot foot : s.feet) {
            StrideWarpingFootDefinition def = foot.definition;
            foot.ikFoot.initialize(skeleton, def.ikFootBone.name());
            foot.fkFoot.initialize(skeleton, def.fkFootBone.name());
            foot.thigh.initialize(skeleton, def.thighBone.name());
            foot.valid = foot.ikFoot.isValid() && foot.fkFoot.isValid() && foot.thigh.isValid();
        }
    }

    @Override
    protected boolean isValidToEvaluate(Skeleton skeleton, Bound s) {
        if (!s.pelvis.isValid() || s.feet.length == 0) {
            return false;
        }
        for (Foot foot : s.feet) {
            if (!foot.valid) {
                return false;
            }
        }
        return true;
    }

    @Override
    protected void updateInternal(AnimGraphInstance instance, Bound s, float dt) {
        if (!s.wasRelevant) {
            resetRuntimeData(s);
        }
        s.cachedDeltaTime += dt;
    }

    @Override
    protected void evaluateSkeletalControl(
            AnimGraphInstance instance,
            Skeleton skeleton,
            Bound s,
            ModelPose model,
            LocalPose local,
            BoneTransforms out) {
        StrideWarpingSettings settings = settings(s);
        float dt = s.cachedDeltaTime;
        s.cachedDeltaTime = 0f;
        s.warped = false;
        s.componentToWorld.set(instance.rigToWorld());
        if (s.ikRoot.isValid()) {
            s.ikRootCS.set(model.matrix(s.ikRoot.index()));
        } else {
            s.ikRootCS.identity();
        }
        settings.floorNormalDirection.asComponentSpaceDirection(
                s.componentToWorld, s.ikRootCS, s.v0.set(UP_CS), s.floorNormalCS);
        settings.gravityDirection.asComponentSpaceDirection(
                s.componentToWorld, s.ikRootCS, s.v0.set(DOWN_CS), s.gravityCS);

        // the stride direction, laid flat on the floor: (n × dir) × n
        s.previousStrideDirectionCS.set(s.strideDirectionCS);
        strideDirection.eval(instance, s.strideDirectionCS);
        if (!IkMath.safeNormalize(s.strideDirectionCS)) {
            s.strideDirectionCS.set(FORWARD_CS);
        }
        boolean graphDriven = settings.mode == WarpingEvaluationMode.Graph;
        float travelled = 0f;
        if (graphDriven) {
            // this branch's own travel, not the graph's: the graph's is diluted by every blend above
            // this node and carries every branch beside it (SkeletalControlNode.State.branchRootMotion)
            System.arraycopy(s.branchRootMotion, 0, s.rootMotion, 0, 4);
            s.v1.set(s.rootMotion[0], s.rootMotion[1], s.rootMotion[2]);
            travelled = s.v1.length();
            // ⚠️ Graph mode overrides the pin with where this sub-graph's root motion went
            // (AnimNode_StrideWarping.cpp:116-122): a four-way walk blended at 45° strides along
            // its own diagonal, which a direction pin left at forward would not. A frame that went
            // nowhere keeps last frame's (GetSafeNormal(…, PreviousStrideDirection))
            s.strideDirectionCS.set(travelled > DELTA ? s.v1.div(travelled) : s.previousStrideDirectionCS);
        }
        if (settings.orientStrideDirectionUsingFloorNormal) {
            s.v1.set(s.floorNormalCS).cross(s.strideDirectionCS);
            s.v1.cross(s.floorNormalCS, s.strideDirectionCS);
            if (!IkMath.safeNormalize(s.strideDirectionCS)) {
                s.strideDirectionCS.set(FORWARD_CS);
            }
        }

        float scale = strideScale.eval(instance);
        if (graphDriven) {
            if (travelled <= 0f && settings.disableIfMissingRootMotion) {
                return; // nothing under this node carries root motion; leave the pose alone
            }
            // over the update the travel was added in, which is the last one (s.deltaSeconds), not
            // every update since the last evaluation
            float rootMotionSpeed = s.deltaSeconds > DELTA ? travelled / s.deltaSeconds : 0f;
            // ⚠️ Divides by the animation's own speed, so below the threshold there is no ratio to
            // take and the scale goes back to 1 rather than to infinity
            scale = rootMotionSpeed <= settings.minRootMotionSpeedThreshold || rootMotionSpeed <= DELTA
                    ? 1f
                    : locomotionSpeed.eval(instance) / rootMotionSpeed;
        }
        s.actualStrideScale = settings.strideScaleModifier.applyTo(s.strideScaleState, scale, dt);
        if (!Float.isFinite(s.actualStrideScale)) {
            s.actualStrideScale = 1f;
        }
        if (graphDriven) {
            // what the sub-graph travelled is what the feet were made to cover
            instance.scaleRootMotion(s.actualStrideScale);
        }

        s.pelvisCS.set(model.matrix(s.pelvis.index()));
        s.v4.set(s.pelvisCS.translation); // the pelvis as the animation had it
        for (Foot foot : s.feet) {
            foot.ikFootCS.set(model.matrix(foot.ikFoot.index()));
            model.matrix(foot.fkFoot.index()).getTranslation(foot.fkFootCS);
            model.matrix(foot.thigh.index()).getTranslation(foot.thighCS);
            foot.fkDistanceToPelvis = foot.fkFootCS.distance(s.v4);
            warpFoot(s, foot);
        }
        solvePelvis(s, dt);
        out.add(s.pelvis.index()).translationRotateScale(s.pelvisCS.translation, s.pelvisCS.rotation, s.pelvisCS.scale);
        s.pelvisOffset.set(s.pelvisCS.translation).sub(s.v4);

        if (settings.compensateIkUsingFkThighRotation) {
            for (Foot foot : s.feet) {
                compensateThigh(s, foot, model, out);
            }
        }
        for (Foot foot : s.feet) {
            out.add(foot.ikFoot.index())
                    .translationRotateScale(foot.ikFootCS.translation, foot.ikFootCS.rotation, foot.ikFootCS.scale);
        }
        s.warped = true;
    }

    // ---- for the gizmo and the tests

    public Bound bound(AnimGraphInstance instance) {
        return state(instance);
    }

    public StrideWarpingSettings settings() {
        return settings;
    }

    public List<StrideWarpingFootDefinition> feet() {
        return feet;
    }

    /**
     * One foot scaled along the stride direction, about a point under its own thigh: the thigh is
     * dropped along gravity onto the plane the foot stands on, and that point, projected onto the
     * plane whose normal is the stride direction, is what the foot is scaled away from.
     */
    private void warpFoot(Bound s, Foot foot) {
        Vector3f ikFoot = foot.ikFootCS.translation;
        // the thigh dropped onto the floor plane through the foot
        Vector3f planeOrigin = s.v0;
        float denominator = s.gravityCS.dot(s.floorNormalCS);
        if (Math.abs(denominator) > DELTA) {
            // LinePlaneIntersection(thigh, thigh + gravity, foot, floorNormal)
            float t = s.v1.set(ikFoot).sub(foot.thighCS).dot(s.floorNormalCS) / denominator;
            planeOrigin.set(foot.thighCS).fma(t, s.gravityCS);
        } else {
            planeOrigin.set(ikFoot);
        }
        // PointPlaneProject(foot, planeOrigin, strideDirection): the origin the scaling happens about
        Vector3f scaleOrigin = s.v2.set(ikFoot);
        float along = s.v3.set(ikFoot).sub(planeOrigin).dot(s.strideDirectionCS);
        scaleOrigin.fma(-along, s.strideDirectionCS);
        // and the foot moved away from it by the scale
        ikFoot.sub(scaleOrigin).mul(s.actualStrideScale).add(scaleOrigin);
    }

    /**
     * Unreal's {@code FIKFootPelvisPullDownSolver::Solve}: the pelvis put where every leg would
     * still be the length the animation had it, averaged over the legs, a few iterations at a time,
     * then sprung and clamped.
     */
    private void solvePelvis(Bound s, float dt) {
        PelvisPullDownSettings pull = settings.pelvisSolver;
        Vector3f initial = s.v4;
        s.adjustedPelvis.set(initial);
        s.deltaAdjustment.set(0f, 0f, 0f);
        float perFoot = 1f / s.feet.length;
        for (int iteration = 0; iteration < pull.adjustmentMaxIterations; iteration++) {
            s.preAdjustment.set(s.adjustedPelvis);
            s.adjustedPelvis.set(0f, 0f, 0f);
            for (Foot foot : s.feet) {
                Vector3f ideal = s.v1.set(s.preAdjustment).sub(foot.ikFootCS.translation);
                if (!IkMath.safeNormalize(ideal)) {
                    ideal.set(UP_CS);
                }
                ideal.mul(foot.fkDistanceToPelvis).add(foot.ikFootCS.translation);
                s.adjustedPelvis.fma(perFoot, ideal);
            }
            s.prevDelta.set(s.deltaAdjustment);
            s.deltaAdjustment.set(s.adjustedPelvis).sub(initial);
            if (s.prevDelta.distance(s.deltaAdjustment) <= pull.adjustmentErrorTolerance) {
                break;
            }
        }
        s.pelvisSpring.update(s.deltaAdjustment, pull.adjustmentStiffness, pull.adjustmentDampingRatio, dt, s.v1);
        s.adjustedPelvis.set(initial).fma(pull.adjustmentAlpha, s.v1);
        float maxDistance = pull.adjustmentMaxDistance;
        if (s.adjustedPelvis.distanceSquared(initial) >= maxDistance * maxDistance) {
            Vector3f away = s.v2.set(s.adjustedPelvis).sub(initial);
            if (IkMath.safeNormalize(away)) {
                s.adjustedPelvis.set(initial).fma(maxDistance, away);
            } else {
                s.adjustedPelvis.set(initial);
            }
        }
        s.pelvisCS.translation.set(s.adjustedPelvis);
    }

    /**
     * The thigh turned so the leg still points at its foot, and — with
     * {@link StrideWarpingSettings#clampIkUsingFkLimits} — the foot pulled back in if the warp put it
     * further away than the animation's leg could reach.
     */
    private void compensateThigh(Bound s, Foot foot, ModelPose model, BoneTransforms out) {
        Trs thigh = s.t0.set(model.matrix(foot.thigh.index()));
        Vector3f adjustedThighLocation = s.v0.set(thigh.translation).add(s.pelvisOffset);
        Vector3f initialDir = s.v1.set(foot.fkFootCS).sub(thigh.translation);
        Vector3f targetDir = s.v2.set(foot.ikFootCS.translation).sub(adjustedThighLocation);
        if (!IkMath.safeNormalize(initialDir) || !IkMath.safeNormalize(targetDir)) {
            return;
        }
        Quaternionf delta = IkMath.findBetweenNormals(initialDir, targetDir, s.q0);
        Quaternionf turned = s.q1.set(delta).mul(thigh.rotation).normalize();
        out.add(foot.thigh.index()).translationRotateScale(adjustedThighLocation, turned, thigh.scale);
        if (settings.clampIkUsingFkLimits) {
            float fkLength = foot.fkFootCS.distance(thigh.translation);
            float ikLength = foot.ikFootCS.translation.distance(adjustedThighLocation);
            if (ikLength > fkLength) {
                foot.ikFootCS.translation.set(adjustedThighLocation).fma(fkLength, targetDir);
            }
        }
    }
}

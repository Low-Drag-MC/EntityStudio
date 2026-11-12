package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.ActorMovementCompensationMode;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneReference;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementInterpolationSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementLegDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementLockType;
import com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementPelvisSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementPlantSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementTraceSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe;
import com.lowdragmc.entitystudio.core.animgraph.control.LimbChain;
import com.lowdragmc.entitystudio.core.animgraph.control.WarpingEvaluationMode;
import com.lowdragmc.entitystudio.core.ik.IkMath;
import com.lowdragmc.entitystudio.core.ik.Plane3;
import com.lowdragmc.entitystudio.core.ik.SpringInterp;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>Foot Placement</b> — Unreal's {@code FAnimNode_FootPlacement} ({@code AnimNode_FootPlacement.cpp},
 * the Animation Warping plugin): the ground under each foot found, the foot held where it landed
 * while the animation says it is planted, lifted with the animation when it says it is not, and the
 * IK foot bones written where a Leg IK downstream should bend the legs to. Design doc 36 §3.1, §6 I2.
 *
 * <p>Per leg, in Unreal's order ({@code EvaluateSkeletalControl_AnyThread :1166}):
 * <ol>
 *   <li><b>gather</b> — the FK and IK feet, the hip and the ball out of the pose; the foot's speed,
 *       from its curve or from how far the ball moved; how high the animation holds the foot above
 *       its own ground plane; how aligned to the ground it should be at that speed;</li>
 *   <li><b>the character</b> — did the body just step up or down; if it did, the plant planes and
 *       the pelvis interpolator are offset so the feet stay where they were in the world and the
 *       springs absorb the step;</li>
 *   <li><b>plant</b> — planted, replanted or unplanted this frame ({@code DeterminePlantType}); a
 *       planted foot holds last frame's world transform, pivoting about the ball or the ankle; an
 *       unplanted one springs its offset from the animation back to nothing;</li>
 *   <li><b>the ground</b> — one probe per foot ({@link GroundProbe}), the hit made into a plant
 *       plane whose height and normal are sprung frame to frame ({@code UpdatePlantingPlaneInterpolation});</li>
 *   <li><b>align</b> — the foot dropped onto the plane keeping the height the animation gave it
 *       above its own ground, turned to the plane's normal, with the twist that turning puts into
 *       the ankle partly taken back ({@code AlignPlantToGround});</li>
 *   <li><b>finalize</b> — the leg kept from over-extending (heel lift first, then the foot pulled
 *       towards the hip), from sinking through the plant plane, from over-compressing; a disabled
 *       leg blended back to the animation ({@code FinalizeFootAlignment}).</li>
 * </ol>
 *
 * <p>Then the pelvis ({@code SolvePelvis}, doc 36 §6 I3): shifted over the feet's offsets, dropped
 * or raised so every leg keeps the reach the animation gave it — the lowest leg's wish weighed
 * against the most extended leg's limit (Johansen 7.4.2) — sprung towards that with its own
 * spring, and the legs finalised against the pelvis that came out. The pelvis is written, and the
 * root with it when asked ({@code bSmoothRootBone}).
 *
 * <p>⚠️ {@code PelvisHeightMode} is declared, shown and read by nothing — as in Unreal 5.8, whose
 * {@code SolvePelvis} considers every leg whatever the mode says.
 *
 * <h2>Where this differs from Unreal, and why</h2>
 * <ul>
 *   <li><b>Root space is component space.</b> Unreal keeps the plant planes and the locked feet
 *       relative to the root bone so a root that moves in the animation carries them. Root motion
 *       here is extracted onto the entity and the root bone stays put, so the two spaces differ by
 *       a constant and the bookkeeping is done once, in component space.</li>
 *   <li><b>No ball bone is allowed.</b> Unreal's {@code IsValidToEvaluate} refuses a leg without one;
 *       a rig with no foot bone at all (hf_man, whose foot is the shin's tail — {@link LimbChain})
 *       has nothing to name. Without a ball the foot pivots about the ankle whatever the lock type
 *       says, the foot's length is zero so no heel ever lifts, and the ball's height is the foot's.</li>
 *   <li><b>No IK foot root bone is allowed</b> either: its plane becomes the rig's origin plane.</li>
 *   <li><b>The probe is a block column, not a sphere sweep</b>, and it runs on the worker — doc 36
 *       §7 Q1; the runtime's {@code BlockColumnProbe} says why that is safe.</li>
 *   <li><b>Lengths are model units</b> (a block on an imported rig), scaled into the world by the
 *       rig's matrix where the world is measured; Unreal's are centimetres.</li>
 *   <li>The foot keeps its animated scale through the alignment; Unreal rebuilds it with scale 1.
 *       A moving base ({@code BaseTranslationDelta}) and the mesh component's teleport threshold are
 *       not modelled: a teleport shows as one unplant.</li>
 * </ul>
 */
public final class FootPlacementNode extends SkeletalControlNode<FootPlacementNode.Bound> {

    /** Unreal's {@code EPlantType}. */
    public enum PlantType {
        Unplanted,
        Planted,
        Replanted
    }

    /** The approach direction in component space: straight down the rig's up axis (Unreal's {@code -FVector::UpVector}). */
    private static final Vector3fc APPROACH_CS = new Vector3f(0f, -1f, 0f);

    private static final Vector3fc UP_CS = new Vector3f(0f, 1f, 0f);
    private static final Vector3fc ZERO = new Vector3f();
    private static final Quaternionf IDENTITY = new Quaternionf();
    private static final float DELTA = 0.00001f;

    private final FootPlacementSettings settings;
    private final List<FootPlacementLegDefinition> legs;

    public FootPlacementNode(
            Links links, FootPlacementSettings settings, List<FootPlacementLegDefinition> legs, int stateSlot) {
        super(links, stateSlot);
        this.settings = settings;
        this.legs = List.copyOf(legs);
    }

    /** One leg, resolved and remembered — Unreal's {@code FLegRuntimeData}. */
    public static final class Leg {
        final FootPlacementLegDefinition definition;
        final LimbChain chain = new LimbChain();
        final BoneReference ikFoot = new BoneReference();
        final BoneReference ball = new BoneReference();
        int hip = -1;
        boolean valid;
        float limbLength;
        float footLength;
        int speedCurve = -1;
        int disableLockCurve = -1;
        int disableLegCurve = -1;
        // FInputPoseData
        final Trs fkFootCS = new Trs();
        final Trs footCS = new Trs();
        final Trs hipCS = new Trs();
        final Trs ballCS = new Trs();
        final Trs footToBall = new Trs();
        final Trs ballToFoot = new Trs();
        float speed;
        float disableLeg;
        float lockAlpha;
        float distanceToPlant;
        float alignmentAlpha;
        // where the foot was, in the world and in the rig
        final Trs alignedFootWS = new Trs();
        final Trs unalignedFootWS = new Trs();
        final Trs alignedFootCS = new Trs();
        final Trs unalignedFootCS = new Trs();
        // FPlantData
        final Plane3 plantPlaneCS = new Plane3();
        PlantType plantType = PlantType.Unplanted;
        PlantType lastPlantType = PlantType.Unplanted;
        final Quaternionf twistCorrection = new Quaternionf();
        float timeSinceFullyUnaligned;
        boolean canReachTarget;
        boolean wantsToPlant;
        // FInterpolationData
        final Trs unalignedFootOffset = new Trs();
        final SpringInterp.VectorState plantOffsetTranslationSpring = new SpringInterp.VectorState();
        final SpringInterp.QuatState plantOffsetRotationSpring = new SpringInterp.QuatState();
        final SpringInterp.FloatState groundHeightSpring = new SpringInterp.FloatState();
        final SpringInterp.QuatState groundRotationSpring = new SpringInterp.QuatState();
        final Vector3f separatingPlaneOffset = new Vector3f();
        final SpringInterp.VectorState separatingPlaneOffsetSpring = new SpringInterp.VectorState();
        // what came out, and what the probe saw — for the gizmo and the tests
        final Trs correctedFootCS = new Trs();
        final Vector3f impactWS = new Vector3f();
        boolean groundFound;

        Leg(FootPlacementLegDefinition definition) {
            this.definition = definition;
        }

        void resetRuntimeData() {
            plantType = PlantType.Unplanted;
            lastPlantType = PlantType.Unplanted;
            twistCorrection.identity();
            timeSinceFullyUnaligned = 0f;
            canReachTarget = false;
            wantsToPlant = false;
            unalignedFootOffset.identity();
            plantOffsetTranslationSpring.reset();
            plantOffsetRotationSpring.reset();
            groundHeightSpring.reset();
            groundRotationSpring.reset();
            separatingPlaneOffset.set(0f, 0f, 0f);
            separatingPlaneOffsetSpring.reset();
            groundFound = false;
        }

        public FootPlacementLegDefinition definition() {
            return definition;
        }

        public boolean isValid() {
            return valid;
        }

        public PlantType plantType() {
            return plantType;
        }

        public float speed() {
            return speed;
        }

        public float alignmentAlpha() {
            return alignmentAlpha;
        }

        public float distanceToPlant() {
            return distanceToPlant;
        }

        public float limbLength() {
            return limbLength;
        }

        public boolean groundFound() {
            return groundFound;
        }

        /** The FK foot as the animation had it, component space. */
        public Vector3f fkFoot(Vector3f dest) {
            return dest.set(fkFootCS.translation);
        }

        /** The IK foot as it came in, component space. */
        public Vector3f ikFootIn(Vector3f dest) {
            return dest.set(footCS.translation);
        }

        /** The IK foot as it went out, component space. */
        public Vector3f correctedFoot(Vector3f dest) {
            return dest.set(correctedFootCS.translation);
        }

        public Trs correctedFootTransform(Trs dest) {
            return dest.set(correctedFootCS);
        }

        /** Where the probe last met the ground, world space — meaningful when {@link #groundFound()}. */
        public Vector3f impact(Vector3f dest) {
            return dest.set(impactWS);
        }

        /** The smoothed plant plane, component space. */
        public Plane3 plantPlane(Plane3 dest) {
            return dest.set(plantPlaneCS);
        }
    }

    public static final class Bound extends State {
        final Leg[] legs;
        final BoneReference pelvis = new BoneReference();
        final BoneReference ikRoot = new BoneReference();
        // FPelvisRuntimeData
        final Trs pelvisFKCS = new Trs();
        final Trs ikRootCS = new Trs();
        final Trs pelvisCS = new Trs();
        final Vector3f footMidpointCS = new Vector3f();
        final Vector3f pelvisTranslationOffset = new Vector3f();
        final SpringInterp.VectorState pelvisTranslationSpring = new SpringInterp.VectorState();
        float disablePelvis;
        int disablePelvisCurve = -1;
        float maxOffsetSqrd;
        // FCharacterData
        final Vector3f componentMoveDeltaWS = new Vector3f();
        final Vector3f velocityWS = new Vector3f();
        final Vector3f smoothCapsuleGroundNormalWS = new Vector3f(0f, 1f, 0f);
        final SpringInterp.QuatState smoothNormalSpring = new SpringInterp.QuatState();
        boolean isOnGround;
        // the node's own
        boolean firstUpdate = true;
        float cachedDeltaTime;
        final Vector3f lastComponentLocation = new Vector3f();
        float unplantRadiusSqrd;
        float replantRadiusSqrd;
        float cosHalfUnplantAngle;
        float cosHalfReplantAngle;
        // the frame — Unreal's FEvaluationContext
        final Trs componentToWorld = new Trs();
        final Trs worldToComponent = new Trs();
        final Matrix4f worldToRigMatrix = new Matrix4f();
        final Vector3f approachDirWS = new Vector3f(0f, -1f, 0f);
        final Vector3f upWS = new Vector3f(0f, 1f, 0f);
        float unitScale = 1f;
        GroundProbe probe = GroundProbe.NONE;
        final float[] rootMotion = new float[4];
        // scratch
        final Vector3f v0 = new Vector3f();
        final Vector3f v1 = new Vector3f();
        final Vector3f v2 = new Vector3f();
        final Vector3f v3 = new Vector3f();
        final Vector3f v4 = new Vector3f();
        final Vector3f v5 = new Vector3f();
        final Vector3f v6 = new Vector3f();
        final Vector3f v7 = new Vector3f();
        final Vector3f v8 = new Vector3f();
        final Vector3f v9 = new Vector3f();
        final float[] range = new float[3];
        final Trs t8 = new Trs();
        final Trs t0 = new Trs();
        final Trs t1 = new Trs();
        final Trs t2 = new Trs();
        final Trs t3 = new Trs();
        final Trs t4 = new Trs();
        final Trs t5 = new Trs();
        final Trs t6 = new Trs();
        final Trs t7 = new Trs();
        final Plane3 p0 = new Plane3();
        final Plane3 p1 = new Plane3();
        final Plane3 p2 = new Plane3();
        final Plane3 p3 = new Plane3();
        final Quaternionf q0 = new Quaternionf();
        final Quaternionf q1 = new Quaternionf();
        final Quaternionf q2 = new Quaternionf();
        final Quaternionf q3 = new Quaternionf();
        final Quaternionf q4 = new Quaternionf();
        final Quaternionf q5 = new Quaternionf();
        final Quaternionf q6 = new Quaternionf();
        final Quaternionf q7 = new Quaternionf();
        final Matrix4f m0 = new Matrix4f();
        final Matrix4f m1 = new Matrix4f();
        final Matrix4f m2 = new Matrix4f();
        final Matrix3f m3 = new Matrix3f();

        Bound(int jointCount, List<FootPlacementLegDefinition> definitions) {
            super(jointCount);
            legs = new Leg[definitions.size()];
            for (int i = 0; i < legs.length; i++) {
                legs[i] = new Leg(definitions.get(i));
            }
        }

        public Leg leg(int index) {
            return legs[index];
        }

        public int legCount() {
            return legs.length;
        }

        public boolean isOnGround() {
            return isOnGround;
        }

        public boolean isFirstUpdate() {
            return firstUpdate;
        }

        public Vector3f pelvisTranslationOffset(Vector3f dest) {
            return dest.set(pelvisTranslationOffset);
        }

        /** The pelvis as the animation had it, component space. */
        public Vector3f pelvisIn(Vector3f dest) {
            return dest.set(pelvisFKCS.translation);
        }

        /** The pelvis as it went out, component space. */
        public Vector3f pelvisOut(Vector3f dest) {
            return dest.set(pelvisCS.translation);
        }

        public boolean isPelvisValid() {
            return pelvis.isValid();
        }
    }

    // ---- the hooks

    @Override
    protected Bound newState(AnimGraphBinding binding) {
        return new Bound(binding.skeleton().jointCount(), legs);
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        super.reset(instance);
        Bound s = state(instance);
        for (Leg leg : s.legs) {
            leg.speedCurve = intern(instance, leg.definition.speedCurveName);
            leg.disableLockCurve = intern(instance, leg.definition.disableLockCurveName);
            leg.disableLegCurve = intern(instance, leg.definition.disableLegCurveName);
        }
        s.disablePelvisCurve = intern(instance, settings.pelvisSettings.disablePelvisCurveName);
        resetRuntimeData(s);
    }

    private static int intern(AnimGraphInstance instance, String curve) {
        return curve.isEmpty() ? -1 : instance.internCurve(curve);
    }

    /** {@code ResetRuntimeData}: every spring, offset and plant forgotten; the next evaluation is a first one. */
    private static void resetRuntimeData(Bound s) {
        s.pelvisTranslationOffset.set(0f, 0f, 0f);
        s.pelvisTranslationSpring.reset();
        for (Leg leg : s.legs) {
            leg.resetRuntimeData();
        }
        s.firstUpdate = true;
    }

    @Override
    protected void initializeBoneReferences(Skeleton skeleton, Bound s) {
        s.pelvis.initialize(skeleton, settings.pelvisBone.name());
        s.ikRoot.initialize(skeleton, settings.ikFootRootBone.name());
        for (Leg leg : s.legs) {
            FootPlacementLegDefinition def = leg.definition;
            leg.ikFoot.initialize(skeleton, def.ikFootBone.name());
            leg.ball.initialize(skeleton, def.ballBone.name());
            boolean resolved = leg.chain.resolve(
                    skeleton,
                    def.fkFootBone.name(),
                    def.lowerBone.name(),
                    Math.max(def.numBonesInLimb, 1),
                    s.m0,
                    s.m1,
                    s.m2);
            leg.valid = resolved && leg.ikFoot.isValid();
            leg.hip = leg.valid ? leg.chain.joint(leg.chain.count - 1) : -1;
            leg.limbLength = leg.valid ? chainLength(skeleton, leg.chain, s.m0, s.v0) : 0f;
            // FootLength = |ball's bind translation| — the ball is a child of the foot
            leg.footLength = leg.ball.isValid()
                    ? skeleton.bindTransform(leg.ball.index(), s.m0)
                            .getTranslation(s.v0)
                            .length()
                    : 0f;
        }
    }

    /** {@code FindChainLengthRootBoneIndex}'s sum: the bind-pose length of every link, foot to hip. */
    private static float chainLength(Skeleton skeleton, LimbChain chain, Matrix4f scratch, Vector3f v) {
        float length = 0f;
        for (int i = 0; i < chain.count - 1; i++) {
            int joint = chain.joint(i);
            if (joint < 0) {
                length += chain.tailLocal.length();
            } else {
                length +=
                        skeleton.bindTransform(joint, scratch).getTranslation(v).length();
            }
        }
        return length;
    }

    @Override
    protected boolean isValidToEvaluate(Skeleton skeleton, Bound s) {
        if (!s.pelvis.isValid()) {
            return false;
        }
        for (Leg leg : s.legs) {
            if (!leg.valid) {
                return false;
            }
        }
        return true;
    }

    @Override
    protected void updateInternal(AnimGraphInstance instance, Bound s, float dt) {
        // just became relevant again: start afresh rather than spring from where the feet were
        if (!s.firstUpdate && !s.wasRelevant) {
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
        float dt = s.cachedDeltaTime;
        s.cachedDeltaTime = 0f;
        // ---- the frame: Unreal's FEvaluationContext
        Matrix4f rigToWorld = instance.rigToWorld();
        s.componentToWorld.set(rigToWorld);
        s.worldToComponent.invert(s.componentToWorld);
        rigToWorld.invertAffine(s.worldToRigMatrix);
        s.approachDirWS.set(APPROACH_CS);
        s.componentToWorld.transformDirection(s.approachDirWS);
        IkMath.safeNormalize(s.approachDirWS);
        s.upWS.set(s.approachDirWS).negate();
        s.unitScale = rigToWorld.transformDirection(s.v0.set(UP_CS)).length();
        s.probe = instance.groundProbe();
        instance.peekRootMotion(s.rootMotion);
        s.probe.velocity(s.velocityWS);

        FootPlacementPlantSettings plant = settings.plantSettings;
        gatherPelvisDataFromInputs(instance, s, model);
        for (Leg leg : s.legs) {
            gatherLegDataFromInputs(instance, s, leg, model, dt);
        }
        // the plant limits, in the world's units — Unreal recomputes them per frame too
        float unplantRadius = plant.unplantRadius * s.unitScale;
        s.unplantRadiusSqrd = unplantRadius * unplantRadius;
        s.replantRadiusSqrd = s.unplantRadiusSqrd * plant.replantRadiusRatio * plant.replantRadiusRatio;
        s.cosHalfUnplantAngle = (float) Math.cos(Math.toRadians(plant.unplantAngle / 2.0));
        s.cosHalfReplantAngle = (float) Math.cos(Math.toRadians(plant.unplantAngle * plant.replantAngleRatio / 2.0));

        processCharacterState(s, dt);
        calculateFootMidpoint(s);
        for (Leg leg : s.legs) {
            processFootAlignment(s, leg, rigToWorld, dt);
        }
        // based on the ground alignment, the best pelvis transform — then sprung towards it
        solvePelvis(s);
        if (settings.pelvisSettings.enableInterpolation) {
            updatePelvisInterpolation(s, dt);
        }
        s.disablePelvis = s.disablePelvisCurve >= 0 ? instance.curveValue(s.disablePelvisCurve) : 0f;
        s.pelvisCS.blend(s.pelvisCS, s.pelvisFKCS, s.disablePelvis);
        s.pelvisCS.toMatrix(out.add(s.pelvis.index()));
        if (settings.interpolationSettings.smoothRootBone) {
            // the root smoothed by the same amount as the hips
            Trs root = s.t3.set(model.matrix(0));
            root.translation.add(s.pelvisCS.translation).sub(s.pelvisFKCS.translation);
            root.toMatrix(out.add(0));
        }

        for (Leg leg : s.legs) {
            finalizeFootAlignment(s, leg);
            leg.correctedFootCS.toMatrix(out.add(leg.ikFoot.index()));
        }
        s.lastComponentLocation.set(s.componentToWorld.translation);
        s.firstUpdate = false;
    }

    // ---- the pelvis

    /**
     * Unreal's {@code -0.05f} on {@code DesiredOffsetMin} ({@code SolvePelvis}): half a millimetre of
     * its centimetres, so the pelvis sits a hair below the leg that wants it highest. In model units.
     */
    private static final float PELVIS_NUDGE = 0.0005f;

    private static final float BIG = 3.4e38f;

    /**
     * {@code SolvePelvis}: the pelvis shifted sideways over the feet's offsets (the horizontal
     * rebalancing), then dropped or raised to the height that lets every leg keep the reach the
     * animation gave it — Johansen's thesis, chapter 7.4.2: each leg's desired, maximum and minimum
     * offset, the pelvis put between the lowest desired and the lowest maximum in proportion, and
     * clamped between what the most compressed leg allows and the most extended one.
     */
    private void solvePelvis(Bound s) {
        FootPlacementPelvisSettings pelvis = settings.pelvisSettings;
        s.pelvisCS.set(s.pelvisFKCS);
        if (s.legs.length == 0) {
            return;
        }
        Trs rebalanced = s.t8.set(s.pelvisFKCS);
        Vector3f pelvisOffsetDelta = s.v8.set(0f, 0f, 0f);
        if (pelvis.horizontalRebalancingWeight != 0f) {
            int count = s.legs.length;
            Vector3f average = s.v0.set(0f, 0f, 0f);
            for (Leg leg : s.legs) {
                Vector3f offset = s.v1.set(leg.alignedFootCS.translation).sub(leg.footCS.translation);
                average.fma(1f / count, offset);
            }
            // the vertical part removed
            average.fma(-average.dot(APPROACH_CS), APPROACH_CS).mul(pelvis.horizontalRebalancingWeight);
            pelvisOffsetDelta.set(average);
            rebalanced.translation.add(average);
        }
        float maxOffsetMin = BIG;
        float desiredOffsetMin = BIG;
        float desiredOffsetAvg = 0f;
        float minOffsetMax = -BIG;
        int count = s.legs.length;
        for (Leg leg : s.legs) {
            findPelvisOffsetRangeForLimb(s, leg, leg.alignedFootCS.translation, rebalanced, s.range);
            float desired = s.range[0];
            float max = s.range[1];
            float min = s.range[2];
            desiredOffsetAvg += desired / count;
            desiredOffsetMin = Math.min(desiredOffsetMin, desired);
            maxOffsetMin = Math.min(maxOffsetMin, max);
            minOffsetMax = Math.max(minOffsetMax, min);
        }
        float minToAvg = desiredOffsetAvg - desiredOffsetMin;
        float minToMax = maxOffsetMin - desiredOffsetMin;
        desiredOffsetMin -= PELVIS_NUDGE;
        // in cases like crouching this favours over-compressing to preserve the other leg's pose
        float divisor = minToAvg + minToMax;
        float pelvisOffsetZ = Math.abs(divisor) < IkMath.KINDA_SMALL
                ? desiredOffsetMin
                : desiredOffsetMin + (minToAvg * minToMax) / divisor;
        // The hips kept inside what every leg can take — Unreal's
        // FMath::Clamp(PelvisOffsetZ, MinOffsetMax, MaxOffsetMin) (:1974), spelled the way Unreal
        // spells it: Max(Min(X, MaxValue), MinValue) (UnrealMathUtility.h:594).
        //
        // The two bounds do cross — one foot far enough above the other and the high leg's
        // compression bound rises past the low leg's extension bound, with no offset suiting both —
        // and Unreal's spelling hands that tie to the lower argument, so the high leg keeps its pose
        // and the low leg over-extends for the heel lift and the pull towards the hip to clean up.
        // ⚠️ But the tie never reaches here: each leg's desired offset lies inside its own maximum,
        // so the minimum taken over the legs keeps desiredOffsetMin <= maxOffsetMin, minToMax >= 0,
        // and the blend above lands inside [desiredOffsetMin, maxOffsetMin] — already below
        // minOffsetMax whenever the bounds cross. Both spellings therefore return the same number;
        // this one is here because it is Unreal's. Measured, not assumed: the mutation that swaps it
        // for "X < min ? min : min(X, max)" survives the whole suite.
        pelvisOffsetZ = Math.max(Math.min(pelvisOffsetZ, maxOffsetMin), minOffsetMax);
        pelvisOffsetDelta.fma(-pelvisOffsetZ, APPROACH_CS);
        s.pelvisCS.translation.add(pelvisOffsetDelta);
    }

    /**
     * {@code FindPelvisOffsetRangeForLimb}: for one leg, how far the pelvis may move along the
     * approach direction — {@code out[0]} the offset that keeps the animation's reach,
     * {@code out[1]} the most it may extend, {@code out[2]} the least it may compress. Intersections
     * of the vertical line through the hip with spheres about the plant target of the desired and
     * the maximum reach (Johansen 7.4.2), after the target is pulled towards the FK foot by the
     * heel-lift share and kept within the horizontal limit.
     */
    private void findPelvisOffsetRangeForLimb(
            Bound s, Leg leg, Vector3fc plantTargetIn, Trs pelvisTransform, float[] out) {
        FootPlacementPelvisSettings pelvis = settings.pelvisSettings;
        Vector3f plantTarget = s.v0.set(plantTargetIn);
        Trs hipToPelvis = s.t4.relative(leg.hipCS, s.pelvisFKCS, s.t5);
        Trs hipTransform = s.t5.mul(pelvisTransform, hipToPelvis);
        Vector3f hipLocation = s.v9.set(hipTransform.translation);
        Vector3f desiredExtensionDelta = s.v1.set(leg.footCS.translation).sub(leg.hipCS.translation);
        float desiredExtension = desiredExtensionDelta.length();
        float maxExtension = maxLimbExtension(desiredExtension, leg.limbLength);
        Plane3 footPlane = s.p0.set(plantTarget, UP_CS);
        float hipHeight = footPlane.planeDot(hipLocation);
        Vector3f desiredPlantTarget = s.v2.set(plantTarget);
        Vector3f maxPlantTarget = s.v3.set(plantTarget);
        // no horizontal adjustments when the foot is above the hip
        if (hipHeight > 0f) {
            // the input pose's foot and the hip projected onto the ground-aligned foot plane
            Vector3f fkFootProjected = footPlane.project(s.v4.set(leg.footCS.translation));
            Vector3f hipProjected = footPlane.project(s.v5.set(hipLocation));
            float initialFootOffset = hipProjected.distance(fkFootProjected);
            // the IK foot moved towards the FK foot by about the foot's length: the heel lifts before the hips drop
            Vector3f toFKFoot = s.v7.set(fkFootProjected).sub(plantTarget);
            float toFKDistance = toFKFoot.length();
            IkMath.safeNormalize(toFKFoot);
            plantTarget.fma(Math.min(toFKDistance, leg.footLength) * pelvis.heelLiftRatio, toFKFoot);
            Vector3f targetFootToHip = s.v4.set(hipProjected).sub(plantTarget);
            float targetFootOffset = targetFootToHip.length();
            IkMath.safeNormalize(targetFootToHip);
            maxPlantTarget.set(plantTarget);
            adjustByOrthogonalLimit(
                    maxExtension,
                    pelvis.maxOffsetHorizontal,
                    maxPlantTarget,
                    hipHeight,
                    initialFootOffset,
                    targetFootOffset,
                    targetFootToHip);
            desiredPlantTarget.set(plantTarget);
            adjustByOrthogonalLimit(
                    desiredExtension,
                    pelvis.maxOffsetHorizontal,
                    desiredPlantTarget,
                    hipHeight,
                    initialFootOffset,
                    targetFootOffset,
                    targetFootToHip);
        }
        // the vertical line through the hip, started above it by the trace's reach, meets the spheres about the targets
        Vector3f lineOrigin = s.v4.set(hipLocation).fma(-settings.traceSettings.endOffset, APPROACH_CS);
        sphereDistToLine(maxPlantTarget, maxExtension, lineOrigin, APPROACH_CS, s.v5, s.v7);
        out[1] = s.v5.sub(hipLocation).dot(UP_CS);
        sphereDistToLine(desiredPlantTarget, desiredExtension, lineOrigin, APPROACH_CS, s.v5, s.v7);
        out[0] = s.v5.sub(hipLocation).dot(UP_CS);
        // the minimum, from the foot's height alone: a foot near the hip's height is a bad pose
        float minExtension = minLimbExtension(desiredExtension, leg.limbLength);
        Vector3f minOffsetLocation = s.v5.set(desiredPlantTarget).fma(minExtension, UP_CS);
        // limited by the foot's height: the foot can always be brought closer to the ground afterwards
        out[2] = minOffsetLocation.sub(hipLocation).dot(UP_CS) - leg.distanceToPlant;
    }

    /**
     * {@code FindPlantLocationAdjustedByOrtogonalLimit}: the plant target moved towards the projected
     * hip when it is further out than a leg of {@code legLength} could reach with the hip dropped
     * by no more than {@code maxHipOffset} — unless the input pose already had it further.
     */
    private static void adjustByOrthogonalLimit(
            float legLength,
            float maxHipOffset,
            Vector3f inOutTarget,
            float hipHeight,
            float initialFootOffset,
            float targetFootOffset,
            Vector3fc targetFootToHipDir) {
        float minHeight = hipHeight - maxHipOffset;
        float maxFootOffset = (float) Math.sqrt(Math.max(0f, legLength * legLength - minHeight * minHeight));
        float maxFootOffsetClamped = Math.max(initialFootOffset, maxFootOffset);
        if (targetFootOffset > maxFootOffsetClamped) {
            inOutTarget.fma(targetFootOffset - maxFootOffsetClamped, targetFootToHipDir);
        }
    }

    /**
     * {@code UpdatePelvisInterpolationRootSpace}: the offset from the animation's pelvis clamped to
     * {@code MaxOffset} and sprung — clamped <i>before</i> the spring, so the limit is smoothed too
     * and may be exceeded only by the spring's own overshoot.
     */
    private void updatePelvisInterpolation(Bound s, float dt) {
        FootPlacementPelvisSettings pelvis = settings.pelvisSettings;
        Vector3f desiredOffset = s.v0.set(s.pelvisCS.translation).sub(s.pelvisFKCS.translation);
        if (desiredOffset.lengthSquared() > s.maxOffsetSqrd) {
            clampToMaxSize(desiredOffset, pelvis.maxOffset);
        }
        // the spring may hyper-extend or compress; FinalizeFootAlignment solves that
        SpringInterp.interp(
                s.pelvisTranslationOffset,
                desiredOffset,
                s.pelvisTranslationSpring,
                pelvis.linearStiffness,
                pelvis.linearDamping,
                dt,
                1f,
                0f);
        s.pelvisCS.translation.set(s.pelvisFKCS.translation).add(s.pelvisTranslationOffset);
    }

    // ---- gather

    private void gatherPelvisDataFromInputs(AnimGraphInstance instance, Bound s, ModelPose model) {
        s.pelvisFKCS.set(model.matrix(s.pelvis.index()));
        if (s.ikRoot.isValid()) {
            s.ikRootCS.set(model.matrix(s.ikRoot.index()));
        } else {
            s.ikRootCS.identity();
        }
        s.maxOffsetSqrd = settings.pelvisSettings.maxOffset * settings.pelvisSettings.maxOffset;
    }

    /** {@code GatherLegDataFromInputs}. */
    private void gatherLegDataFromInputs(AnimGraphInstance instance, Bound s, Leg leg, ModelPose model, float dt) {
        FootPlacementPlantSettings plant = settings.plantSettings;
        Vector3f lastBallLocation = s.v0.set(leg.ballCS.translation);
        // the FK foot: a joint of the leg, or the shin's tail carried by the shin
        if (leg.chain.footIsVirtual) {
            Matrix4f lower = model.matrix(leg.chain.joint(1));
            leg.fkFootCS.set(lower);
            leg.fkFootCS.translation.set(leg.chain.tailLocal);
            lower.transformPosition(leg.fkFootCS.translation);
        } else {
            leg.fkFootCS.set(model.matrix(leg.chain.joint(0)));
        }
        Trs ballRaw = s.t0;
        if (leg.ball.isValid()) {
            ballRaw.set(model.matrix(leg.ball.index()));
        } else {
            ballRaw.set(leg.fkFootCS); // no ball: the ball IS the foot
        }
        leg.footCS.set(model.matrix(leg.ikFoot.index()));
        leg.hipCS.set(model.matrix(leg.hip));
        leg.footToBall.relative(ballRaw, leg.fkFootCS, s.t1);
        leg.ballToFoot.invert(leg.footToBall);
        // the IK foot may not be at the FK foot: the ball is assumed at the same relative place
        leg.ballCS.mul(leg.footCS, leg.footToBall);

        if (s.firstUpdate) {
            leg.alignedFootCS.set(leg.footCS);
            leg.alignedFootWS.mul(s.componentToWorld, leg.footCS);
            leg.unalignedFootCS.set(leg.alignedFootCS);
            leg.unalignedFootWS.set(leg.alignedFootWS);
            leg.plantPlaneCS.set(s.ikRootCS.translation, UP_CS);
            leg.plantType = PlantType.Unplanted;
            leg.lastPlantType = PlantType.Unplanted;
            lastBallLocation.set(leg.ballCS.translation);
        }

        if (settings.plantSpeedMode == WarpingEvaluationMode.Graph) {
            // how far the ball moved, plus how far the body took it — in the rig's own frame
            Vector3f delta = s.v1.set(leg.ballCS.translation).sub(lastBallLocation);
            if (s.probe.hasBody()) {
                // ⚠️ Unreal adds the graph's root motion here, because in Unreal the capsule follows
                // it and nothing else moves the body. Here the body is the mover's: root motion
                // reaches it as a layered move, and a locomotion clip that has none is carried by
                // the capsule at whatever speed the mover picks — which is every walk in this
                // project. So the body's motion is read off the mover, root motion included, and
                // the foot on the ground counts as still while the animation slides it back under
                // the body. Unreal's own answer for capsule-driven clips is a speed curve baked per
                // clip, which cannot know the capsule's speed either. Doc 36 §4.
                Vector3f bodyMoveCS = s.componentToWorld
                        .inverseTransformDirection(s.v2.set(s.velocityWS))
                        .mul(dt);
                delta.add(bodyMoveCS);
            } else {
                delta.add(s.rootMotion[0], s.rootMotion[1], s.rootMotion[2]);
            }
            leg.speed = dt > 0f ? delta.length() / dt : plant.speedThreshold;
        } else {
            // a leg with no curve is assumed unplanted, as Unreal assumes for a curve missing from the stream
            leg.speed = leg.speedCurve >= 0 ? instance.curveValue(leg.speedCurve) : plant.speedThreshold;
        }
        leg.disableLeg = leg.disableLegCurve >= 0 ? instance.curveValue(leg.disableLegCurve) : 0f;
        leg.lockAlpha = 1f - (leg.disableLockCurve >= 0 ? instance.curveValue(leg.disableLockCurve) : 0f);
        leg.distanceToPlant = calcTargetPlantPlaneDistance(s, leg);
        leg.alignmentAlpha = alignmentAlpha(leg.speed);
    }

    /** {@code CalcTargetPlantPlaneDistance}: how high the animation holds the foot (or the ball, whichever is lower) above its own ground plane. */
    private static float calcTargetPlantPlaneDistance(Bound s, Leg leg) {
        Vector3f rootUp = s.v3.set(UP_CS);
        s.ikRootCS.transformDirection(rootUp);
        Plane3 groundPlane = s.p0.set(s.ikRootCS.translation, rootUp);
        float foot = groundPlane.distanceAlong(leg.footCS.translation, APPROACH_CS);
        float ball = groundPlane.distanceAlong(leg.ballCS.translation, APPROACH_CS);
        return Math.min(foot, ball);
    }

    /** {@code GetAlignmentAlpha}: 1 at the speed threshold and below, 0 at the unalignment threshold and above. */
    private float alignmentAlpha(float speed) {
        FootPlacementPlantSettings plant = settings.plantSettings;
        float min = plant.unalignmentSpeedThreshold;
        float max = plant.speedThreshold;
        float divisor = max - min;
        float pct;
        if (Math.abs(divisor) < IkMath.KINDA_SMALL) {
            pct = speed >= max ? 1f : 0f;
        } else {
            pct = (speed - min) / divisor;
        }
        return clamp01(pct);
    }

    // ---- the character

    /** {@code ProcessCharacterState}: the body's own vertical move this frame, and what absorbs it. */
    private void processCharacterState(Bound s, float dt) {
        FootPlacementPelvisSettings pelvis = settings.pelvisSettings;
        Vector3f location = s.componentToWorld.translation;
        Vector3f lastLocation = s.v0.set(s.firstUpdate ? location : s.lastComponentLocation);
        if (s.firstUpdate) {
            s.smoothCapsuleGroundNormalWS.set(s.upWS);
            s.smoothNormalSpring.reset();
        }
        boolean wasOnGround = s.isOnGround;
        s.isOnGround = s.probe.isOnGround();
        s.componentMoveDeltaWS.set(0f, 0f, 0f);
        boolean onGround = !pelvis.disablePelvisOffsetInAir || (s.isOnGround && wasOnGround);
        if (onGround && pelvis.actorMovementCompensationMode != ActorMovementCompensationMode.ComponentSpace) {
            Vector3f adjustedLast = s.v1;
            if (pelvis.actorMovementCompensationMode == ActorMovementCompensationMode.SuddenMotionOnly) {
                Vector3f floorNormal = s.probe.floorNormal(s.v2);
                Quaternionf slopeDelta = IkMath.findBetweenNormals(s.smoothCapsuleGroundNormalWS, floorNormal, s.q0);
                SpringInterp.interp(
                        s.q1.identity(),
                        slopeDelta,
                        s.smoothNormalSpring,
                        settings.interpolationSettings.floorAngularStiffness,
                        1f,
                        dt,
                        1f,
                        0f);
                s.q1.transform(s.smoothCapsuleGroundNormalWS);
                IkMath.safeNormalize(s.smoothCapsuleGroundNormalWS);
                // compensate for sudden capsule moves: last frame's location slid along the floor to under this one
                if (Math.abs(s.approachDirWS.dot(s.smoothCapsuleGroundNormalWS)) > DELTA) {
                    s.p0.set(lastLocation, s.smoothCapsuleGroundNormalWS)
                            .intersect(location, s.approachDirWS, adjustedLast);
                } else {
                    adjustedLast.set(location);
                }
            } else {
                adjustedLast.set(lastLocation); // compensate for all moves
            }
            // only the vertical motion
            Vector3f move = s.v2.set(location).sub(adjustedLast);
            Vector3f capsuleMoveOffsetWS = s.v3.set(s.upWS).mul(move.dot(s.upWS));
            s.componentMoveDeltaWS.sub(capsuleMoveOffsetWS);
            if (capsuleMoveOffsetWS.lengthSquared() > IkMath.KINDA_SMALL * IkMath.KINDA_SMALL) {
                Vector3f capsuleMoveOffsetCS =
                        s.componentToWorld.inverseTransformDirection(s.v4.set(capsuleMoveOffsetWS));
                // offsetting the interpolators lets them solve the sudden delta smoothly instead of following it and
                // popping
                s.pelvisTranslationOffset.sub(capsuleMoveOffsetCS);
                Vector3f back = s.v5.set(capsuleMoveOffsetCS).negate();
                for (Leg leg : s.legs) {
                    leg.plantPlaneCS.translateBy(back);
                }
            }
        }
        // the component's own move, uphill and downhill included
        s.componentMoveDeltaWS.add(s.v2.set(location).sub(lastLocation));
    }

    private static void calculateFootMidpoint(Bound s) {
        s.footMidpointCS.set(0f, 0f, 0f);
        int count = s.legs.length;
        for (Leg leg : s.legs) {
            s.footMidpointCS.fma(1f / count, leg.footCS.translation);
        }
    }

    // ---- plant and align

    /** {@code ProcessFootAlignment}: the lock, the plant plane, and the foot aligned onto it. */
    private void processFootAlignment(Bound s, Leg leg, Matrix4f rigToWorld, float dt) {
        FootPlacementPlantSettings plant = settings.plantSettings;
        if (plant.reconstructWorldPlantFromVelocity) {
            // last frame's plant in the rig, minus what the character's velocity moved it
            leg.alignedFootWS.mul(s.componentToWorld, leg.alignedFootCS);
            leg.alignedFootWS.translation.fma(-dt, s.velocityWS);
            leg.unalignedFootWS.mul(s.componentToWorld, leg.unalignedFootCS);
            leg.unalignedFootWS.translation.fma(-dt, s.velocityWS);
        }
        Trs inputFootWS = s.t0.mul(s.componentToWorld, leg.footCS);
        Trs lastAlignedWS = s.t1.set(leg.alignedFootWS);
        Trs lastUnalignedWS = s.t2.set(leg.unalignedFootWS);

        leg.lastPlantType = leg.plantType;
        determinePlantType(s, leg, inputFootWS, lastAlignedWS);
        boolean planted = leg.plantType != PlantType.Unplanted;
        if (planted) {
            Trs currentPlantedWS = s.t3.identity();
            switch (plant.lockType) {
                case Unlocked -> {}
                case PivotAroundBall -> footPivotAroundBallWS(s, leg, lastUnalignedWS, currentPlantedWS);
                case PivotAroundAnkle -> {
                    // the location only
                    currentPlantedWS.set(inputFootWS);
                    currentPlantedWS.translation.set(lastUnalignedWS.translation);
                }
                case LockRotation -> currentPlantedWS.set(lastUnalignedWS); // roll and twist are adjusted dynamically
            }
            Trs plantedCS = s.t4.mul(s.worldToComponent, currentPlantedWS);
            // the locked transform is aligned to the ground; conserve the input pose's ground alignment
            s.p0.set(leg.footCS.translation, APPROACH_CS).project(plantedCS.translation);
            // the offset relative to the input foot: planted ∘ input⁻¹, so that offset ∘ input = planted
            s.t5.invert(leg.footCS);
            leg.unalignedFootOffset.mul(plantedCS, s.t5);
            leg.plantOffsetTranslationSpring.reset();
            leg.plantOffsetRotationSpring.reset();
            // if we planted, we are fully unaligned
            leg.timeSinceFullyUnaligned = 0f;
        } else {
            // no plant: the offset springs out
            updatePlantOffsetInterpolation(leg, dt);
            // unplanted, and fully unaligned the first time the alignment alpha reaches zero
            if (leg.timeSinceFullyUnaligned > 0f || Math.abs(leg.alignmentAlpha) < IkMath.KINDA_SMALL) {
                leg.timeSinceFullyUnaligned += dt;
            }
        }
        // a replant radius equal to the unplant radius: clamp and slide instead of unplanting
        if (plant.replantRadiusRatio >= 1f) {
            clampToMaxSize(leg.unalignedFootOffset.translation, plant.unplantRadius);
        }
        if (plant.replantAngleRatio >= 1f) {
            clampAngle(leg.unalignedFootOffset.rotation, (float) Math.toRadians(plant.unplantAngle));
        }
        Trs footUnalignedCS = s.t3.mul(leg.unalignedFootOffset, leg.footCS);
        if (plant.separatingDistance > 0f) {
            separateFeet(s, leg, footUnalignedCS, dt);
        }
        // blend the input pose with the unaligned, foot-locked transform; at lock alpha 0 the foot is free
        Trs blended = s.t4.blend(leg.footCS, footUnalignedCS, leg.lockAlpha);
        leg.unalignedFootCS.set(blended);
        leg.unalignedFootWS.mul(s.componentToWorld, blended);

        // the smooth plant plane
        Plane3 plantPlaneWS = s.p1.set(leg.plantPlaneCS).transformBy(rigToWorld, s.m3, s.v0);
        updatePlantingPlaneInterpolation(s, leg, leg.unalignedFootWS, lastAlignedWS, plantPlaneWS, dt);
        leg.plantPlaneCS.set(plantPlaneWS).transformBy(s.worldToRigMatrix, s.m3, s.v0);

        // the unaligned foot moved to the required distance from the plant plane along the approach direction
        leg.alignedFootWS.set(leg.unalignedFootWS);
        alignPlantToGround(s, leg, plantPlaneWS, leg.alignedFootWS);
        leg.alignedFootCS.mul(s.worldToComponent, leg.alignedFootWS);
        leg.alignedFootWS.mul(s.componentToWorld, leg.alignedFootCS);
    }

    /** {@code DeterminePlantType}: planted, replanted or unplanted this frame. */
    private void determinePlantType(Bound s, Leg leg, Trs fkWS, Trs currentWS) {
        FootPlacementPlantSettings plant = settings.plantSettings;
        boolean wasPlanted = leg.plantType != PlantType.Unplanted;
        boolean wantedToPlant = leg.wantsToPlant;
        leg.wantsToPlant = wantsToPlant(leg);
        leg.plantType = PlantType.Unplanted;
        if (!leg.wantsToPlant) {
            return;
        }
        if (wasPlanted) {
            // test for un-plant; the limits are not exceeded when the replant radius equals the unplant radius
            float horizontalSqrd = horizontalDistanceSqrd(s, currentWS.translation, fkWS.translation);
            boolean translationExceeded = plant.replantRadiusRatio < 1f && horizontalSqrd > s.unplantRadiusSqrd;
            boolean rotationExceeded =
                    plant.replantAngleRatio < 1f && Math.abs(leg.twistCorrection.w) < s.cosHalfUnplantAngle;
            if (!translationExceeded && !rotationExceeded) {
                leg.plantType = leg.lastPlantType; // carry over the last plant
            }
        } else if (!wantedToPlant) {
            // the FK foot was not planted last frame and is this one: planted
            leg.plantType = PlantType.Planted;
        } else {
            // test for re-plant
            float horizontalSqrd = horizontalDistanceSqrd(s, currentWS.translation, fkWS.translation);
            boolean locationWithin = horizontalSqrd <= s.replantRadiusSqrd;
            boolean twistWithin = Math.abs(leg.twistCorrection.w) >= s.cosHalfReplantAngle;
            if (locationWithin && twistWithin) {
                leg.plantType = PlantType.Replanted;
            }
        }
    }

    /** {@code SizeSquared2D} of {@code a − b}: the distance squared with the up component removed. */
    private static float horizontalDistanceSqrd(Bound s, Vector3fc a, Vector3fc b) {
        Vector3f d = s.v0.set(a).sub(b);
        float up = d.dot(s.upWS);
        return d.lengthSquared() - up * up;
    }

    /** {@code WantsToPlant}: locking on, the foot low enough to the animation's ground and slow enough. */
    private boolean wantsToPlant(Leg leg) {
        FootPlacementPlantSettings plant = settings.plantSettings;
        if (plant.lockType == FootPlacementLockType.Unlocked || Math.abs(leg.lockAlpha) < IkMath.KINDA_SMALL) {
            return false;
        }
        return leg.distanceToPlant < plant.distanceToGround && leg.speed < plant.speedThreshold;
    }

    /** {@code GetFootPivotAroundBallWS}: the foot transform that keeps the ball where it was planted. */
    private static void footPivotAroundBallWS(Bound s, Leg leg, Trs lastPlantWS, Trs dest) {
        Trs ballWS = s.t5.mul(s.componentToWorld, leg.ballCS);
        Trs pinnedBall = s.t6;
        pinnedBall.rotation.set(ballWS.rotation);
        pinnedBall.scale.set(ballWS.scale);
        s.t7.mul(lastPlantWS, leg.footToBall);
        pinnedBall.translation.set(s.t7.translation);
        dest.mul(pinnedBall, leg.ballToFoot);
    }

    /** {@code UpdatePlantOffsetInterpolation}: the offset from the animation sprung towards nothing. */
    private void updatePlantOffsetInterpolation(Leg leg, float dt) {
        FootPlacementInterpolationSettings interp = settings.interpolationSettings;
        SpringInterp.interp(
                leg.unalignedFootOffset.translation,
                ZERO,
                leg.plantOffsetTranslationSpring,
                interp.unplantLinearStiffness,
                interp.unplantLinearDamping,
                dt,
                1f,
                0f);
        SpringInterp.interp(
                leg.unalignedFootOffset.rotation,
                IDENTITY,
                leg.plantOffsetRotationSpring,
                interp.unplantAngularStiffness,
                interp.unplantAngularDamping,
                dt,
                1f,
                0f);
        leg.unalignedFootOffset.scale.set(1f, 1f, 1f);
    }

    /** The separating plane: an unplanted foot kept {@code SeparatingDistance} from the plane through the feet's midpoint. */
    private void separateFeet(Bound s, Leg leg, Trs footUnalignedCS, float dt) {
        FootPlacementPlantSettings plant = settings.plantSettings;
        FootPlacementInterpolationSettings interp = settings.interpolationSettings;
        Vector3f midToFoot = s.v1.set(leg.footCS.translation).sub(s.footMidpointCS);
        // GetSafeNormal2D: horizontal only
        float up = midToFoot.dot(UP_CS);
        Vector3f planeNormal = midToFoot.fma(-up, UP_CS);
        IkMath.safeNormalize(planeNormal);
        Vector3f planeCenter = s.v2.set(s.footMidpointCS).fma(plant.separatingDistance, planeNormal);
        Plane3 separating = s.p0.set(planeCenter, planeNormal);
        float distance = separating.distanceAlong(
                footUnalignedCS.translation, s.v3.set(planeNormal).negate());
        if (leg.plantType == PlantType.Unplanted) {
            Vector3f offset = s.v4.set(0f, 0f, 0f);
            if (distance < 0f) {
                offset.set(planeNormal).mul(-distance);
            }
            if (interp.enableSeparationInterpolation) {
                // ⚠️ the FLOOR stiffness and damping, as Unreal's code has it — not the separation ones it declares
                SpringInterp.interp(
                        leg.separatingPlaneOffset,
                        offset,
                        leg.separatingPlaneOffsetSpring,
                        interp.floorLinearStiffness,
                        interp.floorLinearDamping,
                        dt,
                        1f,
                        0f);
            } else {
                leg.separatingPlaneOffset.set(offset);
            }
            footUnalignedCS.translation.add(leg.separatingPlaneOffset);
        } else {
            leg.separatingPlaneOffset.set(0f, 0f, 0f);
            leg.separatingPlaneOffsetSpring.reset();
        }
    }

    /** {@code UpdatePlantingPlaneInterpolation}: the ground probed, and the plant plane sprung towards what it found. */
    private void updatePlantingPlaneInterpolation(
            Bound s, Leg leg, Trs footWS, Trs lastAlignedWS, Plane3 plane, float dt) {
        FootPlacementInterpolationSettings interp = settings.interpolationSettings;
        FootPlacementTraceSettings trace = settings.traceSettings;
        Vector3fc traceDir = s.approachDirWS;
        Plane3 lastPlane = s.p2.set(plane);
        boolean found = findPlantPlane(s, leg, footWS.translation, plane, leg.impactWS);
        leg.groundFound = found;
        if (!s.isOnGround) {
            // in the air: bring the foot to the source pose
            Vector3f sourceGround = s.v0.set(s.ikRootCS.translation);
            s.componentToWorld.transformPosition(sourceGround);
            plane.set(sourceGround, s.upWS);
        }
        if (!interp.enableFloorInterpolation || s.firstUpdate) {
            return;
        }
        Vector3f current = plane.intersect(footWS.translation, traceDir, s.v1);
        Vector3f last = lastPlane.intersect(lastAlignedWS.translation, traceDir, s.v2);
        Vector3f previous = lastPlane.intersect(footWS.translation, traceDir, s.v3);
        float currentHeight = current.dot(s.upWS);
        float lastDelta = last.dot(s.upWS) - currentHeight;
        float previousDelta = previous.dot(s.upWS) - currentHeight;
        float adjustedPrevious =
                Math.abs(lastDelta) < Math.abs(previousDelta) ? last.dot(s.upWS) : previous.dot(s.upWS);
        if (s.isOnGround) {
            // the plane is kept in the rig: apply the body's delta when it brings us closer to the ground —
            // smooth ground under the capsule is used; a jump is smoothed out in the world like the pelvis's
            float groundPlaneDelta = currentHeight - adjustedPrevious;
            float verticalMove = Math.abs(s.componentMoveDeltaWS.dot(s.upWS));
            if (groundPlaneDelta > 0f) {
                adjustedPrevious += Math.min(verticalMove, groundPlaneDelta);
            } else {
                adjustedPrevious += Math.max(-verticalMove, groundPlaneDelta);
            }
        }
        float springHeight = SpringInterp.interp(
                adjustedPrevious,
                currentHeight,
                leg.groundHeightSpring,
                interp.floorLinearStiffness,
                interp.floorLinearDamping,
                dt,
                1f,
                0f);
        current.fma(springHeight - currentHeight, s.upWS);
        if (trace.maxGroundPenetration >= 0f && found) {
            // keep the interpolation from sinking the foot too far into the ground
            Plane3 ground = s.p3.set(leg.impactWS, plane.normal);
            float distance = ground.distanceAlong(current, traceDir);
            float penetration = -distance - trace.maxGroundPenetration * s.unitScale;
            if (penetration > 0f) {
                current.fma(-penetration, traceDir);
            }
        }
        Quaternionf floorNormalRotation = IkMath.findBetweenNormals(lastPlane.normal, plane.normal, s.q0);
        Quaternionf sprung = SpringInterp.interp(
                s.q1.identity(),
                floorNormalRotation,
                leg.groundRotationSpring,
                interp.floorAngularStiffness,
                interp.floorAngularDamping,
                dt,
                1f,
                0f);
        Vector3f springNormal = s.v4.set(lastPlane.normal);
        sprung.transform(springNormal);
        IkMath.safeNormalize(springNormal);
        plane.set(current, springNormal);
    }

    /** {@code FindPlantPlane} over {@code FindPlantTraceImpact}: the probe, or the mover's floor when it finds nothing. */
    private boolean findPlantPlane(Bound s, Leg leg, Vector3fc startWS, Plane3 planeOut, Vector3f impactOut) {
        FootPlacementTraceSettings trace = settings.traceSettings;
        Vector3f normal = s.v5.set(s.upWS);
        boolean found = false;
        if (trace.enabled) {
            Vector3f start = s.v6.set(startWS).fma(trace.startOffset * s.unitScale, s.approachDirWS);
            float length = (trace.endOffset - trace.startOffset) * s.unitScale;
            found = s.probe.sweep(start, s.approachDirWS, length, trace.sweepRadius * s.unitScale, impactOut, normal);
        }
        if (!found) {
            // no hit, or no probe: the ground plane at the mover's floor, facing back up the trace
            Vector3f floor = s.v7;
            if (!s.probe.floorLocation(floor)) {
                floor.set(s.componentToWorld.translation);
            }
            s.p3.set(floor, s.upWS).intersect(startWS, s.approachDirWS, impactOut);
            normal.set(s.upWS);
        }
        planeOut.set(impactOut, normal);
        return found;
    }

    /**
     * {@code AlignPlantToGround}: the foot's distance from the animation's ground plane is kept over
     * the plant plane; its rotation follows the plane's normal, the twist that puts into the ankle
     * counted ({@code twistCorrection}) and partly taken back.
     */
    private void alignPlantToGround(Bound s, Leg leg, Plane3 plantPlaneWS, Trs footWS) {
        FootPlacementPlantSettings plant = settings.plantSettings;
        Trs inputFootWS = s.t5.mul(s.componentToWorld, leg.footCS);
        Trs ikRootWS = s.t6.mul(s.componentToWorld, s.ikRootCS);
        Vector3f rootUp = ikRootWS.transformDirection(s.v0.set(UP_CS));
        // ⚠️ Unreal's own TODO: one plant plane per animation, so a walk-upstairs animation does not fit
        Plane3 ikRootPlane = s.p3.set(ikRootWS.translation, rootUp);
        float targetDistance = ikRootPlane.distanceAlong(inputFootWS.translation, s.approachDirWS);
        Vector3f correctedLocation = plantPlaneWS
                .intersect(footWS.translation, s.approachDirWS, s.v1)
                .fma(-targetDistance, s.approachDirWS);
        // the relation between the IK reference and the IK root plane's normal is kept
        Quaternionf planeDelta = IkMath.findBetweenNormals(ikRootPlane.normal, plantPlaneWS.normal, s.q0);
        Quaternionf inputAligned =
                s.q1.set(planeDelta).mul(inputFootWS.rotation).normalize();
        // the rotation from the aligned input pose to the unaligned IK foot, and the twist in it about the plane's
        // normal
        Quaternionf unalignedToInput =
                s.q2.set(inputAligned).conjugate().mul(footWS.rotation).normalize();
        Vector3f referenceNormalFootSpace = inputAligned.transformInverse(s.v3.set(plantPlaneWS.normal));
        IkMath.toSwingTwist(unalignedToInput, referenceNormalFootSpace, s.q3, leg.twistCorrection);
        Quaternionf alignedRotation =
                s.q4.set(inputAligned).mul(leg.twistCorrection).normalize();
        // the ankle twist the alignment introduced, about the foot's own forward, reduced by the author's amount
        Quaternionf alignedToUnaligned =
                s.q5.set(alignedRotation).conjugate().mul(footWS.rotation).normalize();
        Vector3f footToBallDir = s.v4.set(leg.footToBall.translation);
        IkMath.safeNormalize(footToBallDir);
        IkMath.toSwingTwist(alignedToUnaligned, footToBallDir, s.q3, s.q6);
        Quaternionf reduced = s.q7.identity().slerp(s.q6, plant.ankleTwistReduction);
        alignedRotation.mul(reduced).normalize();
        footWS.translation.set(correctedLocation);
        footWS.rotation.set(alignedRotation);
    }

    // ---- finalize

    /** {@code FinalizeFootAlignment}: the aligned foot kept within what the leg can reach, out of the plant plane, and off a disabled leg. */
    private void finalizeFootAlignment(Bound s, Leg leg) {
        FootPlacementPlantSettings plant = settings.plantSettings;
        Trs fkPelvisToHip = s.t0.relative(leg.hipCS, s.pelvisFKCS, s.t1);
        Trs finalHip = s.t1.mul(s.pelvisCS, fkPelvisToHip);
        Trs corrected = leg.correctedFootCS.set(leg.alignedFootCS);
        Vector3f correctedBall = s.v0.set(s.t2.mul(corrected, leg.footToBall).translation);

        // avoid hyper-extension
        Vector3f inputHipToFoot = s.v1.set(leg.footCS.translation).sub(leg.hipCS.translation);
        Vector3f correctedHipToFootDir = s.v2.set(corrected.translation).sub(finalHip.translation);
        boolean inputOk = inputHipToFoot.lengthSquared() >= IkMath.KINDA_SMALL * IkMath.KINDA_SMALL;
        boolean correctedOk = IkMath.safeNormalize(correctedHipToFootDir);
        if (inputOk && correctedOk) {
            float desiredExtension = inputHipToFoot.length();
            float maxExtension = maxLimbExtension(desiredExtension, leg.limbLength);
            float currentExtension = corrected.translation.distance(finalHip.translation);
            float hyperExtension = currentExtension - maxExtension;
            float remaining = hyperExtension;
            if (currentExtension > maxExtension) {
                boolean planted = leg.plantType != PlantType.Unplanted;
                if (!planted) {
                    // over-extended and unplanted: the target is unreachable; do not plant until in re-plant range
                    leg.canReachTarget = false;
                }
                boolean recentlyUnplanted = !planted && leg.timeSinceFullyUnaligned == 0f;
                // keep the tip on the spot while unplanting — not before the plant target was reached once
                boolean canLiftHeel =
                        recentlyUnplanted || (planted && leg.canReachTarget) || plant.adjustHeelBeforePlanting;
                if (canLiftHeel) {
                    // scaled by the alignment alpha so it does not pop
                    float maxPullTowardsHip = Math.min(leg.footLength, remaining) * leg.alignmentAlpha;
                    remaining -= maxPullTowardsHip;
                    Vector3f correctedLocation =
                            s.v3.set(corrected.translation).fma(-maxPullTowardsHip, correctedHipToFootDir);
                    if (leg.footLength > 0f) {
                        // rotate the foot to keep the toe where it was
                        Vector3f initialFootToToe = s.v4.set(correctedBall).sub(corrected.translation);
                        Vector3f correctedFootToToe = s.v5.set(correctedBall).sub(correctedLocation);
                        IkMath.safeNormalize(initialFootToToe);
                        IkMath.safeNormalize(correctedFootToToe);
                        Quaternionf deltaSlope = IkMath.findBetweenNormals(initialFootToToe, correctedFootToToe, s.q0);
                        deltaSlope.mul(corrected.rotation, corrected.rotation).normalize();
                    }
                    corrected.translation.set(correctedLocation);
                }
                if (remaining > 0f) {
                    // the rest: the IK bone pulled towards the hip, onto the sphere of the reachable
                    sphereDistToLine(
                            finalHip.translation,
                            maxExtension,
                            corrected.translation,
                            correctedHipToFootDir,
                            s.v3,
                            s.v4);
                    corrected.translation.set(s.v3);
                }
            } else {
                // no over-extension: the target is reachable, and future tip adjustments may happen
                leg.canReachTarget = true;
            }
        }

        // no penetration of the plant plane: neither the foot nor the ball below it, beyond what the animation itself
        // does
        float footDistance = leg.plantPlaneCS.distanceAlong(correctedBall, APPROACH_CS);
        float ballDistance = leg.plantPlaneCS.distanceAlong(corrected.translation, APPROACH_CS);
        float minDistance = Math.min(footDistance, ballDistance) - Math.min(0f, leg.distanceToPlant);
        if (minDistance < 0f) {
            corrected.translation.fma(minDistance, APPROACH_CS);
        }

        // no hyper-compression either: past the hip plane offset by the minimum extension, the foot is moved back to it
        float minExtension = minLimbExtension(Math.abs(inputHipToFoot.dot(APPROACH_CS)), leg.limbLength);
        Plane3 hipPlane = s.p0.set(s.v3.set(finalHip.translation).fma(minExtension, APPROACH_CS), APPROACH_CS);
        float distanceToHipPlane = hipPlane.planeDot(corrected.translation);
        if (distanceToHipPlane < 0f) {
            corrected.translation.fma(-distanceToHipPlane, APPROACH_CS);
        }

        if (leg.disableLeg > 0f) {
            // a disabled leg: the IK foot goes back to the FK foot, where the pelvis offset would carry it
            Trs disabled = s.t2.set(leg.fkFootCS);
            disabled.translation.fma(1f - s.disablePelvis, s.pelvisTranslationOffset);
            corrected.blend(corrected, disabled, leg.disableLeg);
        }
    }

    /** {@code GetMaxLimbExtension}: the desired reach plus a share of what is left of the leg. */
    private float maxLimbExtension(float desiredExtension, float limbLength) {
        if (desiredExtension > limbLength) {
            return desiredExtension;
        }
        return desiredExtension + (limbLength - desiredExtension) * settings.plantSettings.maxExtensionRatio;
    }

    /** {@code GetMinLimbExtension}. */
    private float minLimbExtension(float desiredExtension, float limbLength) {
        return Math.min(desiredExtension, limbLength * settings.plantSettings.minExtensionRatio);
    }

    /** {@code FMath::SphereDistToLine}: the point of the line nearest the sphere's surface, into {@code dest}. */
    static void sphereDistToLine(
            Vector3fc sphereOrigin,
            float radius,
            Vector3fc lineOrigin,
            Vector3fc lineDir,
            Vector3f dest,
            Vector3f scratch) {
        Vector3f toSphere = scratch.set(sphereOrigin).sub(lineOrigin);
        float b = -2f * lineDir.dot(toSphere);
        float c = toSphere.lengthSquared() - radius * radius;
        float d = b * b - 4f * c;
        if (d <= IkMath.KINDA_SMALL) {
            // not intersecting (or tangent): the sphere's point towards the line's nearest point
            Vector3f pointOnLine = dest.set(lineDir).mul(-b * 0.5f).add(lineOrigin);
            Vector3f toLine = scratch.set(pointOnLine).sub(sphereOrigin);
            IkMath.safeNormalize(toLine);
            dest.set(sphereOrigin).fma(radius, toLine);
        } else {
            // two intersections: the one nearest the line's origin
            float e = (float) Math.sqrt(d);
            float t1 = (-b + e) * 0.5f;
            float t2 = (-b - e) * 0.5f;
            float t = Math.abs(t1) == Math.abs(t2) ? Math.abs(t1) : Math.abs(t1) < Math.abs(t2) ? t1 : t2;
            dest.set(lineDir).mul(t).add(lineOrigin);
        }
    }

    // ---- small maths

    /** {@code FVector::GetClampedToMaxSize}. */
    private static void clampToMaxSize(Vector3f v, float max) {
        float lengthSqrd = v.lengthSquared();
        if (lengthSqrd > max * max && lengthSqrd > 0f) {
            v.mul(max / (float) Math.sqrt(lengthSqrd));
        }
    }

    /** A rotation's angle clamped to {@code maxAngle} radians about its own axis, the way Unreal's replant-angle clamp does it. */
    private static void clampAngle(Quaternionf q, float maxAngle) {
        q.normalize();
        if (q.w < 0f) {
            q.set(-q.x, -q.y, -q.z, -q.w);
        }
        float angle = 2f * (float) Math.acos(Math.min(1f, q.w));
        if (Math.abs(angle) <= maxAngle) {
            return;
        }
        float sinHalf = (float) Math.sqrt(Math.max(0f, 1f - q.w * q.w));
        if (sinHalf < IkMath.SMALL) {
            return;
        }
        float ax = q.x / sinHalf;
        float ay = q.y / sinHalf;
        float az = q.z / sinHalf;
        float s = (float) Math.sin(maxAngle * 0.5f);
        q.set(ax * s, ay * s, az * s, (float) Math.cos(maxAngle * 0.5f)).normalize();
    }

    // ---- for the gizmo and the tests

    public Bound bound(AnimGraphInstance instance) {
        return state(instance);
    }

    public FootPlacementSettings settings() {
        return settings;
    }

    public List<FootPlacementLegDefinition> legs() {
        return legs;
    }
}

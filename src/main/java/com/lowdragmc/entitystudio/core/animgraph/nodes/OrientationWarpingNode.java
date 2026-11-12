package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneAxis;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneReference;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.OrientationWarpingSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.WarpBoneRow;
import com.lowdragmc.entitystudio.core.animgraph.control.WarpingEvaluationMode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.ik.IkMath;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Orientation Warping</b> — Unreal's {@code FAnimNode_OrientationWarping}
 * ({@code AnimNode_OrientationWarping.cpp}): the lower body turned onto the direction the body is
 * actually travelling while the spine is turned back by the same amount, so one forward run strafes
 * in every direction with the chest still facing where the character looks.
 *
 * <p>See {@link OrientationWarpingSettings} for what each property is and for the deviations. What
 * this class adds is the order of operations, which is Unreal's and matters:
 *
 * <ol>
 *   <li>the angle is decided — taken from the pin in Manual mode, or measured between the
 *       animation's own root motion direction and the locomotion direction in Graph mode;</li>
 *   <li>it is interpolated toward, countered by the animation's own turning, and clamped;</li>
 *   <li>the root turns, the spine turns back, the IK foot root turns, the IK feet turn back.</li>
 * </ol>
 *
 * <h2>⚠️ The alpha is applied once, by the base class</h2>
 *
 * <p>Unreal multiplies the angle by {@code ActualAlpha} and writes the result in full. This
 * project's {@link SkeletalControlNode} instead writes in full and blends the written joints back
 * toward the animation by {@code 1 − alpha} in local space. Doing Unreal's multiply as well would
 * apply the alpha twice and a half-weight warp would come out at a quarter. So the angle here is
 * <b>not</b> scaled by the alpha — the deviation is in the bookkeeping, not in the result.
 *
 * <p>{@link OrientationWarpingSettings#scaleByGlobalBlendWeight} is a different number and is
 * applied, because nothing else applies it.
 */
public final class OrientationWarpingNode extends SkeletalControlNode<OrientationWarpingNode.Bound> {

    /** Unreal's {@code KINDA_SMALL_NUMBER} guard on an angle that would do nothing. */
    private static final float SMALL_ANGLE_RAD = 1e-4f;

    private final OrientationWarpingSettings settings;
    private final ValuePin orientationAngle;
    private final ValuePin locomotionAngle;
    private final VectorPin locomotionDirection;
    private final VectorPin manualRootMotionVelocity;
    /**
     * The clip whose root motion is read ahead of the playhead — Unreal's {@code CurrentAnimAsset},
     * {@code -1} for none. Handed in by the author exactly as Unreal has it: the node does not go
     * looking for what is playing, because a graph knows and a bone controller does not.
     */
    private final int clipSlot;
    /** The reference lane the clip comes from when its pin is wired to a variable, or {@code -1}. */
    private final int clipRefIndex;

    private final ValuePin clipTime;

    public OrientationWarpingNode(
            Links links,
            OrientationWarpingSettings settings,
            SettingsPins pins,
            ValuePin orientationAngle,
            ValuePin locomotionAngle,
            VectorPin locomotionDirection,
            VectorPin manualRootMotionVelocity,
            int clipSlot,
            int clipRefIndex,
            ValuePin clipTime,
            int stateSlot) {
        super(links, settings, pins, stateSlot);
        this.settings = settings;
        this.orientationAngle = orientationAngle;
        this.locomotionAngle = locomotionAngle;
        this.locomotionDirection = locomotionDirection;
        this.manualRootMotionVelocity = manualRootMotionVelocity;
        this.clipSlot = clipSlot;
        this.clipRefIndex = clipRefIndex;
        this.clipTime = clipTime;
    }

    /** One bone this node turns, and by how much of the angle. */
    private static final class Turn {
        int joint = -1;
        /**
         * The multiple of the warp angle this bone must END UP at, counting what it inherits.
         * {@code NaN} while a spine bone waits to be told what its ancestor reached.
         */
        float target;
    }

    public static final class Bound extends State {
        final BoneReference ikFootRoot = new BoneReference();
        /** The bone the body's share of the turn goes on — {@code 0} when the setting is empty. */
        int rootJoint;

        int[] spine = new int[0];
        float[] spineWeight = new float[0];
        int spineCount;
        int[] ikFeet = new int[0];
        int ikFootCount;

        /** The bones turned this frame, in joint order, with the delta each one contributed. */
        Turn[] turns = new Turn[0];

        Matrix4f[] turnDelta = new Matrix4f[0];
        int turnCount;

        /** Unreal's {@code RootMotionDeltaDirection}, held when the root stops moving. */
        final Vector3f rootMotionDirection = new Vector3f();
        /** Unreal's {@code RootMotionDeltaRotation}, the previous frame's root motion turn. */
        float previousRootMotionYaw;
        /** Unreal's {@code ActualOrientationAngleRad}. */
        float actualAngleRad;
        /** Unreal's {@code CounterCompensateTargetAngleRad}. */
        float counterCompensateTargetRad;
        /** Unreal's {@code bIsFirstUpdate}: the first frame snaps rather than interpolating. */
        boolean firstUpdate = true;
        /** The wired clip's name as last resolved, and what it resolved to — looked up only when it changes. */
        String drivenRef = "";

        Clip drivenClip;

        // ---- readouts, for the gizmo and the tests
        float targetAngleRad;
        final Vector3f locomotionForward = new Vector3f();
        boolean usedFutureRootMotion;
        boolean graphDriven;

        // ---- scratch, so a frame allocates nothing
        final float[] rootMotion = new float[4];
        final Vector3f axis = new Vector3f();
        final Vector3f delta = new Vector3f();
        final Vector3f predicted = new Vector3f();
        final Vector3f v0 = new Vector3f();
        final Vector3f v1 = new Vector3f();
        final Quaternionf q0 = new Quaternionf();
        final Matrix4f m0 = new Matrix4f();
        final Matrix4f m1 = new Matrix4f();
        final Matrix4f m2 = new Matrix4f();
        final Vector3f scale = new Vector3f(1f);
        final Vector3f pivot = new Vector3f();
        final Quaternionf rotation = new Quaternionf();

        Bound(int jointCount) {
            super(jointCount);
        }

        /** Unreal's {@code ActualOrientationAngleRad}, degrees — what the node actually applied. */
        public float appliedAngleDegrees() {
            return (float) Math.toDegrees(actualAngleRad);
        }

        /** The angle it was heading toward, degrees, before interpolation. */
        public float targetAngleDegrees() {
            return (float) Math.toDegrees(targetAngleRad);
        }

        /** Whether the angle came from root motion rather than the pin. */
        public boolean isGraphDriven() {
            return graphDriven;
        }

        /** Whether the look-ahead found a better direction than this frame's — for the gizmo. */
        public boolean usedFutureRootMotion() {
            return usedFutureRootMotion;
        }

        /** The direction the body is travelling, in the rig's space. */
        public Vector3f locomotionForward(Vector3f dest) {
            return dest.set(locomotionForward);
        }

        /** The direction the animation itself travels, in the rig's space. */
        public Vector3f rootMotionDirection(Vector3f dest) {
            return dest.set(rootMotionDirection);
        }

        void size(int spineCapacity, int footCapacity) {
            if (spine.length < spineCapacity) {
                spine = new int[spineCapacity];
                spineWeight = new float[spineCapacity];
            }
            if (ikFeet.length < footCapacity) {
                ikFeet = new int[footCapacity];
            }
            int total = 1 + spineCapacity + 1 + footCapacity;
            if (turns.length < total) {
                turns = new Turn[total];
                turnDelta = new Matrix4f[total];
                for (int i = 0; i < total; i++) {
                    turns[i] = new Turn();
                    turnDelta[i] = new Matrix4f();
                }
            }
        }
    }

    @Override
    protected Bound newState(AnimGraphBinding binding) {
        return new Bound(binding.skeleton().jointCount());
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        super.reset(instance);
        resetRuntimeData(state(instance));
    }

    /** Unreal's {@code Reset}: everything the node remembers between frames, and nothing else. */
    private static void resetRuntimeData(Bound s) {
        s.firstUpdate = true;
        s.rootMotionDirection.set(0f, 0f, 0f);
        s.previousRootMotionYaw = 0f;
        s.actualAngleRad = 0f;
        s.counterCompensateTargetRad = 0f;
        s.usedFutureRootMotion = false;
    }

    @Override
    protected void initializeBoneReferences(Skeleton skeleton, Bound s) {
        String[] spineNames = split(settings.spineBones);
        String[] footNames = split(settings.ikFootBones);
        s.size(spineNames.length, footNames.length);
        s.ikFootRoot.initialize(skeleton, settings.ikFootRootBone.name());
        // empty means Unreal's compact index 0 — see OrientationWarpingSettings.rootBone for why a
        // rig out of glTF may need to say which bone that is.
        // ⚠️ A name the rig does NOT have is a different thing from no name at all, and must not
        // land on the same joint 0: on a rig with several top-level bones that is a helper nobody is
        // skinned to, so a bone renamed in Blender would leave the node reporting an angle,
        // answering hasEvaluated() and turning something invisible. Every other bone here refuses
        // the node when it cannot be found; this one now does too.
        s.rootJoint = settings.rootBone.name().isEmpty() ? 0 : skeleton.indexOf(settings.rootBone.name());

        s.spineCount = 0;
        for (String name : spineNames) {
            int joint = skeleton.indexOf(name);
            if (joint < 0) {
                s.spineCount = 0; // Unreal refuses the whole node on one missing spine bone
                break;
            }
            s.spine[s.spineCount++] = joint;
        }
        // parent before child, which is what the weights below are shared along and what the turns
        // are applied in — our joints are topologically ordered, so the index IS the order
        Arrays.sort(s.spine, 0, s.spineCount);
        shareSpineWeights(skeleton, s);

        s.ikFootCount = 0;
        for (String name : footNames) {
            int joint = skeleton.indexOf(name);
            if (joint < 0) {
                s.ikFootCount = 0;
                break;
            }
            s.ikFeet[s.ikFootCount++] = joint;
        }
    }

    /**
     * Unreal's weight sharing ({@code InitializeBoneReferences} :752-797): one whole counter-turn is
     * divided along each run of ancestors, so a chain of three spine bones takes a third each and
     * the chest ends where it started whatever the chain's length.
     *
     * <p>⚠️ The division is per <b>chain</b>, not per array. A bone whose ancestors already hold
     * weight takes only what is left, which is what makes a Y-shaped set — two chains out of one
     * root — counter-turn each branch once rather than twice.
     */
    private static void shareSpineWeights(Skeleton skeleton, Bound s) {
        Arrays.fill(s.spineWeight, 0, s.spineCount, 0f);
        for (int i = s.spineCount - 1; i >= 0; i--) {
            if (s.spineWeight[i] != 0f) {
                continue;
            }
            float existing = 0f;
            int sharing = 1;
            for (int parent = i - 1; parent >= 0; parent--) {
                if (!isAncestor(skeleton, s.spine[parent], s.spine[i])) {
                    continue;
                }
                if (s.spineWeight[parent] > 0f) {
                    existing += s.spineWeight[parent];
                } else {
                    sharing++;
                }
            }
            float each = (1f - existing) / sharing;
            s.spineWeight[i] = each;
            for (int parent = i - 1; parent >= 0; parent--) {
                if (isAncestor(skeleton, s.spine[parent], s.spine[i]) && s.spineWeight[parent] == 0f) {
                    s.spineWeight[parent] = each;
                }
            }
        }
    }

    private static boolean isAncestor(Skeleton skeleton, int maybeAncestor, int joint) {
        for (int at = skeleton.joint(joint).parent();
                at >= 0;
                at = skeleton.joint(at).parent()) {
            if (at == maybeAncestor) {
                return true;
            }
        }
        return false;
    }

    /**
     * The bone names of a {@code ;}-separated list of {@link WarpBoneRow}s.
     *
     * <p>⚠️ Rows, not bare names: a row is written {@code bone=Spine_01} by
     * {@code SettingsRowCodec}, so splitting on {@code ;} and taking the pieces as names finds a
     * rig with no bone called {@code bone=Spine_01} and silently warps nothing.
     */
    private static String[] split(String packed) {
        if (packed == null || packed.isBlank()) {
            return new String[0];
        }
        String[] parts = packed.split(";");
        int kept = 0;
        for (String part : parts) {
            if (!part.isBlank()) {
                parts[kept++] = WarpBoneRow.parse(part.trim()).bone.name();
            }
        }
        return Arrays.copyOf(parts, kept);
    }

    @Override
    protected boolean isValidToEvaluate(Skeleton skeleton, Bound s) {
        // Unreal's IsValidToEvaluate (:678-731), in its order: no spine, no IK foot root or no IK
        // feet and the node does nothing — a turn with nothing to turn back is just spinning the
        // character, which the mover already does
        // ⚠️ The bones only. Unreal also refuses here when a Manual angle is 0 or ±180, but it can
        // read its own property; this hook is handed no instance, so a pin cannot be evaluated in
        // it — and a version of this that "read" the pin anyway got 0 every time and disabled the
        // node for ever. The angle check is in evaluate, where the pin exists.
        return s.rootJoint >= 0 && s.spineCount != 0 && s.ikFootRoot.isValid() && s.ikFootCount != 0;
    }

    /** Unreal's {@code IsInvalidWarpingAngleDegrees}: 0 and ±180 both warp by nothing. */
    private static boolean isNothingAngle(float degrees) {
        float normalized = IkMath.normalizeAngleDegrees(degrees);
        return Math.abs(normalized) < 0.01f || Math.abs(Math.abs(normalized) - 180f) < 0.01f;
    }

    private float orientationAngleDegrees(AnimGraphInstance instance) {
        return instance == null ? 0f : orientationAngle.eval(instance);
    }

    @Override
    protected void updateInternal(AnimGraphInstance instance, Bound s, float dt) {
        if (!s.wasRelevant) {
            resetRuntimeData(s);
        }
    }

    @Override
    protected void evaluateSkeletalControl(
            AnimGraphInstance instance,
            Skeleton skeleton,
            Bound s,
            ModelPose model,
            LocalPose local,
            BoneTransforms out) {
        OrientationWarpingSettings settings = settings(s);
        float dt = s.deltaSeconds;
        // ⚠️⚠️⚠️ NEGATED, and this is the whole reason the node turns the way a player expects.
        //
        // The angle is the one Calculate Direction and Unreal both produce: positive means the body
        // is travelling to its RIGHT. Unreal is left-handed with Z up, so a positive rotation about
        // its up axis carries forward (+X) towards right (+Y) and the two agree for free. This
        // project is right-handed with Y up, and a rig faces −Z with its right at +X — so a positive
        // rotation about +Y carries forward towards the body's LEFT, the mirror of what was asked.
        //
        // Renaming Unreal's axis Z → Y answers "about which axis" and leaves "in which direction"
        // wrong, which is a warp that turns the legs to the far side of the travel — and looks, from
        // behind, exactly like a warp that works, because the magnitude is right.
        //
        // Negating here rather than at each use is deliberate: every angle in this node is read and
        // written about this vector (signedAngle, rotateAxis, rotationAbout, rotateRootMotion), so
        // one negation turns the node's whole public convention over at once and cannot be applied
        // an odd number of times. Flattening is unaffected — a plane has no handedness.
        axisVector(settings.rotationAxis, s.axis).negate();
        s.usedFutureRootMotion = false;
        s.graphDriven = settings.mode == WarpingEvaluationMode.Graph;

        float targetRad;
        if (s.graphDriven) {
            targetRad = graphAngle(instance, s, dt);
        } else {
            float degrees = IkMath.normalizeAngleDegrees(orientationAngle.eval(instance));
            if (isNothingAngle(degrees)) {
                // Unreal's IsValidToEvaluate refuses the node outright for these two angles: 0 warps
                // by nothing and ±180 folds the character in half. Nothing is written and nothing is
                // remembered, so the node is as if it had not run — which is what Unreal means.
                return;
            }
            targetRad = (float) Math.toRadians(degrees);
        }
        s.targetAngleRad = targetRad;

        float maxCorrectionRad = (float) Math.toRadians(settings.maxCorrectionDegrees);
        if (settings.rotationInterpSpeed > 0f && !s.firstUpdate) {
            float smoothed = IkMath.interpTo(s.actualAngleRad, targetRad, dt, settings.rotationInterpSpeed);
            // Unreal clamps the STEP as well as the total, which is what keeps a big target change
            // from popping through in one frame
            s.actualAngleRad =
                    Math.clamp(smoothed, s.actualAngleRad - maxCorrectionRad, s.actualAngleRad + maxCorrectionRad);
        } else {
            s.actualAngleRad = targetRad;
        }
        s.actualAngleRad = Math.clamp(s.actualAngleRad, -maxCorrectionRad, maxCorrectionRad);
        // ⚠️ NOT multiplied by the alpha — the base class blends the writes by it. See the class note.
        if (settings.scaleByGlobalBlendWeight) {
            s.actualAngleRad *= s.blendWeight;
        }
        if (!Float.isFinite(s.actualAngleRad)) {
            s.actualAngleRad = 0f;
        }
        s.firstUpdate = false;

        float distributed = Math.clamp(settings.distributedBoneOrientationAlpha, 0f, 1f);
        applyTurns(skeleton, s, model, out, distributed);
    }

    /**
     * Unreal's graph-driven branch (:205-358): the angle between where the animation is going and
     * where the body is going, and the root motion re-aimed by it on the way out.
     */
    private float graphAngle(AnimGraphInstance instance, Bound s, float dt) {
        OrientationWarpingSettings settings = settings(s);
        instance.peekRootMotion(s.rootMotion);
        if (settings.useManualRootMotionVelocity) {
            manualRootMotionVelocity.eval(instance, s.delta).mul(dt);
        } else {
            s.delta.set(s.rootMotion[0], s.rootMotion[1], s.rootMotion[2]);
        }
        flatten(s.delta, s.axis);
        locomotionForward(instance, s);

        float previousYaw = s.previousRootMotionYaw;
        s.previousRootMotionYaw = s.rootMotion[3];

        float speed = dt > 0f ? s.delta.length() / dt : 0f;
        if (speed < settings.minRootMotionSpeedThreshold) {
            // Unreal snaps the TARGET to zero and lets the interpolation carry the rest, so a
            // character slowing to a stop unwinds rather than snapping straight
            return 0f;
        }

        s.v0.set(s.rootMotionDirection);
        if (s.delta.lengthSquared() > IkMath.KINDA_SMALL * IkMath.KINDA_SMALL) {
            s.rootMotionDirection.set(s.delta).normalize();
        }
        float target = signedAngle(s.rootMotionDirection, s.locomotionForward, s.axis);

        if (settings.locomotionAngleDeltaThreshold > 0f
                && Math.abs(Math.toDegrees(target)) > settings.locomotionAngleDeltaThreshold) {
            // Unreal's guard against a forward animation played while travelling backwards: warping
            // 180° folds the character in half, so the locomotion direction is inverted instead
            target = unwind(target + (float) Math.PI);
            s.rootMotionDirection.negate();
        }

        target = preferFutureRootMotion(instance, s, target);
        target = counterCompensate(s, previousYaw, dt, target);

        // Unreal rotates the root motion delta by the warped angle and puts it back, so the body
        // travels where the feet were just pointed — without this the two disagree by the warp
        instance.rotateRootMotion(s.axis, target);
        return target;
    }

    /**
     * Unreal's {@code TargetTime} look-ahead (:263-320, Experimental): a clip can travel in several
     * directions, and a frame that happens to point sideways asks for a warp the next frame undoes.
     * Whichever of now and {@code TargetTime} ahead needs the smaller warp wins.
     */
    private float preferFutureRootMotion(AnimGraphInstance instance, Bound s, float target) {
        OrientationWarpingSettings settings = settings(s);
        if (settings.targetTime <= 0f || (clipSlot < 0 && clipRefIndex < 0)) {
            return target;
        }
        Clip clip =
                clipRefIndex >= 0 ? drivenClip(instance, s) : instance.binding().clip(clipSlot);
        if (clip == null || clip.rootMotion() == null) {
            return target;
        }
        float from = clipTime.eval(instance);
        clip.rootMotion().deltaBetween(from, from + settings.targetTime, clip.loop(), s.predicted);
        flatten(s.predicted, s.axis);
        if (s.predicted.lengthSquared() <= IkMath.KINDA_SMALL * IkMath.KINDA_SMALL) {
            return target;
        }
        s.predicted.normalize();
        float futureError = signedAngle(s.predicted, s.locomotionForward, s.axis);
        if (Math.abs(futureError) + IkMath.KINDA_SMALL < Math.abs(target)) {
            // ⚠️ The root motion direction is NOT updated: it is what is playing, not what is
            // coming, and moving it would break the counter-compensation that reads its delta
            s.usedFutureRootMotion = true;
            return futureError;
        }
        return target;
    }

    /** The clip a variable names this frame — the same lookup a Sequence Player with a wired clip makes. */
    @Nullable
    private Clip drivenClip(AnimGraphInstance instance, Bound s) {
        Object ref = instance.getRef(clipRefIndex);
        String name = ref instanceof String text ? text : "";
        if (!name.equals(s.drivenRef)) {
            s.drivenRef = name;
            AnimGraphBinding.BoundClip bound = instance.binding().dynamicClip(name);
            s.drivenClip = bound == null ? null : bound.clip();
        }
        return s.drivenClip;
    }

    /**
     * Unreal's counter-compensation (:322-344): the animation's own turning is handed straight
     * through instead of being fought by the interpolator.
     */
    private float counterCompensate(Bound s, float previousYaw, float dt, float target) {
        if (!settings.counterCompensateInterpolationByRootMotion
                || s.v0.lengthSquared() <= IkMath.KINDA_SMALL * IkMath.KINDA_SMALL) {
            return target;
        }
        // the previous direction is relative to the previous rotation delta, so it is unrotated by
        // it before the two are compared — Unreal's PreviousRootMotionDeltaRotation.UnrotateVector
        s.q0.identity().rotateAxis(-previousYaw, s.axis.x, s.axis.y, s.axis.z);
        s.q0.transform(s.v1.set(s.v0));
        float rootTurn = signedAngle(s.rootMotionDirection, s.v1, s.axis);
        float maxCompensate = (float) Math.toRadians(settings.maxRootMotionDeltaToCompensateDegrees);
        if (Math.abs(rootTurn) >= maxCompensate) {
            return target; // a pop this big is a pivot or a bad blend, not the animation turning
        }
        s.counterCompensateTargetRad += rootTurn;
        float applied = IkMath.interpTo(0f, s.counterCompensateTargetRad, dt, settings.counterCompensateInterpSpeed);
        s.actualAngleRad = unwind(s.actualAngleRad + applied);
        s.counterCompensateTargetRad -= applied;
        return target;
    }

    /** Unreal's locomotion forward (:230-248): the vector wins over the angle when it is set. */
    private void locomotionForward(AnimGraphInstance instance, Bound s) {
        locomotionDirection.eval(instance, s.v1);
        if (s.v1.lengthSquared() > IkMath.KINDA_SMALL * IkMath.KINDA_SMALL) {
            // the pin is a world direction; the pose is the rig's, so it comes back to the rig
            s.m0.set(instance.rigToWorld()).invert().transformDirection(s.locomotionForward.set(s.v1));
        } else {
            float radians = (float) Math.toRadians(IkMath.normalizeAngleDegrees(locomotionAngle.eval(instance)));
            // forward is -Z in this project's rig space, as it is for every model it imports
            s.locomotionForward.set(0f, 0f, -1f).rotateAxis(radians, s.axis.x, s.axis.y, s.axis.z);
        }
        flatten(s.locomotionForward, s.axis);
        if (s.locomotionForward.lengthSquared() > IkMath.KINDA_SMALL * IkMath.KINDA_SMALL) {
            s.locomotionForward.normalize();
        }
    }

    /**
     * The three turns, in Unreal's order (:605-672) and by its arithmetic.
     *
     * <p>⚠️ Unreal mutates a component-space pose that re-derives a child from its parent on demand,
     * so each bone it reads already carries the turns of everything above it. This project's writes
     * are collected and applied at the end, so the same effect is built by hand: every bone's final
     * transform is its own, with the delta of each turned ancestor applied in joint order. Skipping
     * that would counter-turn the spine against a root that had not moved yet.
     */
    private void applyTurns(Skeleton skeleton, Bound s, ModelPose model, BoneTransforms out, float distributed) {
        s.turnCount = 0;
        if (Math.abs(s.actualAngleRad) < SMALL_ANGLE_RAD) {
            return;
        }
        // ⚠️⚠️⚠️ Each bone is given the orientation it must END UP with, and its own share is then
        // whatever is left after what it inherits. Unreal instead writes the shares directly —
        // alpha on the root, 1 − alpha on the IK foot root, and so on — which is exact only because
        // a USkeleton has one root and everything hangs under it. A glTF rig does not oblige: on
        // hf_man the IK foot root IS the root bone (both are {@code Root}) and the IK markers are
        // top-level siblings of it rather than its children. Unreal's shares on that rig give the
        // root alpha + 1 and the feet nothing, which is a character whose legs never turn.
        //
        // Targets, as multiples of the angle:
        //   IK foot root  1     — the lower body faces the way the body travels. That is the node.
        //   the root      alpha — the body's own share of getting there
        //   spine i       what its ancestor has, less its share of one whole turn, so the top of the
        //                 spine reaches 0 and the upper body has not moved
        //   IK feet       alpha — a foot follows the BODY turning and ignores the IK chain's extra
        addTarget(s, s.rootJoint, distributed);
        for (int i = 0; i < s.spineCount; i++) {
            addTarget(s, s.spine[i], Float.NaN); // filled below: it needs what it inherits first
        }
        addTarget(s, s.ikFootRoot.index(), 1f);
        for (int i = 0; i < s.ikFootCount; i++) {
            addTarget(s, s.ikFeet[i], distributed);
        }
        sortTurnsByJoint(s);

        float cumulative = 0f;
        float spineBase = 0f;
        int previousSpine = -1;
        for (int i = 0; i < s.turnCount; i++) {
            Turn turn = s.turns[i];
            float inherited = 0f;
            for (int a = i - 1; a >= 0; a--) {
                if (isAncestor(skeleton, s.turns[a].joint, turn.joint)) {
                    inherited = s.turns[a].target; // nearest turned ancestor: its total is the offset
                    break;
                }
            }
            if (Float.isNaN(turn.target)) {
                // ⚠️⚠️ Measured from what the spine hangs under, NOT from the bone above it.
                //
                // Unreal takes −angle × alpha × weight off EVERY spine bone, so each one gives back
                // its own share of the SAME whole turn. Written as targets that is
                // base × (1 − running total of the weights), where base is the orientation at the
                // top of the chain. Using the bone above instead multiplies the fractions together:
                // three bones at a third each come out 2/3, 2/9, 0 instead of 2/3, 1/3, 0 — the
                // middle of the spine short by a third of its share, the ends right.
                //
                // ⚠️ Two bones is the one length where the two agree (½ × ½ = 1 − ½), and two bones
                // is what a fixture reaches for, so this is invisible until a rig has three. Unreal's
                // own mannequin has spine_01..03.
                if (previousSpine < 0 || !isAncestor(skeleton, previousSpine, turn.joint)) {
                    cumulative = 0f; // a second chain under the same root starts its own
                    spineBase = inherited;
                }
                cumulative = Math.min(1f, cumulative + weightOf(s, turn.joint));
                turn.target = spineBase * (1f - cumulative);
                previousSpine = turn.joint;
            }
            s.m1.set(model.matrix(turn.joint));
            for (int a = 0; a < i; a++) {
                if (isAncestor(skeleton, s.turns[a].joint, turn.joint)) {
                    s.m1.mulLocal(s.turnDelta[a]);
                }
            }
            float angle = s.actualAngleRad * (turn.target - inherited);
            s.m1.getTranslation(s.pivot);
            rotationAbout(s.axis, angle, s.pivot, s.turnDelta[i], s.m2);
            s.m1.mulLocal(s.turnDelta[i]);
            model.matrix(turn.joint).getScale(s.scale);
            s.m1.getUnnormalizedRotation(s.rotation).normalize();
            s.m1.getTranslation(s.v0);
            out.add(turn.joint).translationRotateScale(s.v0, s.rotation, s.scale);
        }
    }

    /**
     * ⚠️ One entry per bone, and a <b>later target wins</b>. A rig may name the same bone twice: on
     * hf_man the body's root and the IK foot root are both {@code Root}. Two entries would each read
     * the pose from before the other, because a bone is not its own ancestor. The IK foot root is
     * added last on purpose — where the two disagree, the lower body facing its travel is the whole
     * point of the node and the body's share is only how it gets there.
     */
    private static void addTarget(Bound s, int joint, float target) {
        if (joint < 0) {
            return;
        }
        for (int i = 0; i < s.turnCount; i++) {
            if (s.turns[i].joint == joint) {
                s.turns[i].target = target;
                return;
            }
        }
        Turn turn = s.turns[s.turnCount];
        turn.joint = joint;
        turn.target = target;
        s.turnCount++;
    }

    /** The share of one whole counter-turn this spine bone carries, or 0 when it is not one. */
    private static float weightOf(Bound s, int joint) {
        for (int i = 0; i < s.spineCount; i++) {
            if (s.spine[i] == joint) {
                return s.spineWeight[i];
            }
        }
        return 0f;
    }

    /** Insertion sort: the set is a handful of bones and this runs every frame. */
    private static void sortTurnsByJoint(Bound s) {
        for (int i = 1; i < s.turnCount; i++) {
            for (int j = i; j > 0 && s.turns[j - 1].joint > s.turns[j].joint; j--) {
                Turn swap = s.turns[j - 1];
                s.turns[j - 1] = s.turns[j];
                s.turns[j] = swap;
            }
        }
    }

    /** {@code translate(pivot) · rotate(axis, angle) · translate(-pivot)}, into {@code dest}. */
    private static void rotationAbout(Vector3f axis, float angle, Vector3f pivot, Matrix4f dest, Matrix4f scratch) {
        dest.translation(pivot)
                .rotate(angle, axis.x, axis.y, axis.z)
                .mulAffine(scratch.translation(-pivot.x, -pivot.y, -pivot.z), dest);
    }

    /**
     * Unreal's {@code GetAxisVector}, with its Z read as this project's Y — the axis itself, before
     * the handedness correction its one caller applies.
     */
    private static Vector3f axisVector(BoneAxis axis, Vector3f dest) {
        return switch (axis) {
            case X -> dest.set(1f, 0f, 0f);
            case Z -> dest.set(0f, 0f, 1f);
            default -> dest.set(0f, 1f, 0f);
        };
    }

    /** Drops whatever part of {@code v} lies along the axis — Unreal flattens both inputs. */
    private static void flatten(Vector3f v, Vector3f axis) {
        float along = v.dot(axis);
        v.sub(axis.x * along, axis.y * along, axis.z * along);
    }

    /** Unreal's {@code SignedAngleRadBetweenNormals}, sign from the cross product against the axis. */
    private static float signedAngle(Vector3f from, Vector3f to, Vector3f axis) {
        float dot = Math.clamp(from.dot(to), -1f, 1f);
        float angle = (float) Math.acos(dot);
        float cross = (from.y * to.z - from.z * to.y) * axis.x
                + (from.z * to.x - from.x * to.z) * axis.y
                + (from.x * to.y - from.y * to.x) * axis.z;
        return cross >= 0f ? angle : -angle;
    }

    /** Unreal's {@code FMath::UnwindRadians}: back into (−π, π]. */
    private static float unwind(float radians) {
        while (radians > Math.PI) {
            radians -= 2f * (float) Math.PI;
        }
        while (radians < -Math.PI) {
            radians += 2f * (float) Math.PI;
        }
        return radians;
    }

    public OrientationWarpingSettings settings() {
        return settings;
    }

    public Bound bound(AnimGraphInstance instance) {
        return state(instance);
    }
}

package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneReference;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.LookAtSettings;
import com.lowdragmc.entitystudio.core.ik.IkMath;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Look At</b> — Unreal's {@code FAnimNode_LookAt} ({@code AnimNode_LookAt.cpp}): one bone turned
 * so an axis of its own points at a target — a bone in the pose with the location pin as an offset
 * in that bone's space, or the pin alone as a point in the world. The turn may be clamped to an
 * angle, kept in the plane of a look-up axis, and swung to a new target over a time with one of
 * Unreal's seven easings. A head following a target, a turret, an eye.
 *
 * <p>Unreal's order ({@code EvaluateSkeletalControl_AnyThread}): the target in component space;
 * the interpolation bookkeeping — a target that moved past the trigger threshold starts a new
 * swing from the old one, the time already accumulated by {@link #updateInternal}; the look-at
 * point lerped between the two by the eased alpha; {@code AnimationCore::SolveAim} from the bone's
 * transformed axes ({@link IkMath#solveAim}); the delta rotation put in front of the bone's.
 *
 * <p>⚠️ One deviation: once the swing's time is up Unreal leaves the look-at point at the last
 * frame's lerp — {@code CurrentLookAtLocation} is only written while {@code alpha < 1} — so a
 * swing of sixty frames ends a frame short of its target and stays there. Here a finished swing
 * looks at the target.
 */
public final class LookAtNode extends SkeletalControlNode<LookAtNode.Bound> {

    private static final Vector3f DEFAULT_LOOK_AT = new Vector3f(0f, 1f, 0f);
    private static final Vector3f DEFAULT_LOOK_UP = new Vector3f(1f, 0f, 0f);

    private final String boneToModify;
    private final LookAtSettings settings;
    private final VectorPin lookAtLocation;

    public LookAtNode(
            Links links,
            String boneToModify,
            LookAtSettings settings,
            SettingsPins pins,
            VectorPin lookAtLocation,
            int stateSlot) {
        super(links, settings, pins, stateSlot);
        this.boneToModify = boneToModify;
        this.settings = settings;
        this.lookAtLocation = lookAtLocation;
    }

    public static final class Bound extends State {
        final BoneReference bone = new BoneReference();
        final BoneReference target = new BoneReference();
        final Vector3f location = new Vector3f();
        // Unreal's transient data
        final Vector3f currentTargetLocation = new Vector3f();
        final Vector3f previousTargetLocation = new Vector3f();
        final Vector3f currentLookAtLocation = new Vector3f();
        float accumulatedInterpolationTime;
        // for the gizmo
        final Vector3f boneLocation = new Vector3f();
        final Vector3f aimAfter = new Vector3f();
        // scratch
        final Matrix4f work = new Matrix4f();
        final Matrix4f worldToRig = new Matrix4f();
        final Vector3f targetCS = new Vector3f();
        final Vector3f aim = new Vector3f();
        final Vector3f up = new Vector3f();
        final Vector3f a = new Vector3f();
        final Vector3f b = new Vector3f();
        final Quaternionf delta = new Quaternionf();
        final Quaternionf boneRotation = new Quaternionf();
        final Vector3f boneTranslation = new Vector3f();
        final Vector3f boneScale = new Vector3f();

        Bound(int jointCount) {
            super(jointCount);
        }

        /** Where the bone is looking this frame — the interpolated point, component space. */
        public Vector3f currentLookAt(Vector3f dest) {
            return dest.set(currentLookAtLocation);
        }

        /** The target this frame, component space — the end of the swing. */
        public Vector3f currentTarget(Vector3f dest) {
            return dest.set(currentTargetLocation);
        }

        /** The target the swing started from. */
        public Vector3f previousTarget(Vector3f dest) {
            return dest.set(previousTargetLocation);
        }

        public Vector3f boneLocation(Vector3f dest) {
            return dest.set(boneLocation);
        }

        /** The look-at axis after the turn, component space, unit. */
        public Vector3f aim(Vector3f dest) {
            return dest.set(aimAfter);
        }

        public float accumulatedInterpolationTime() {
            return accumulatedInterpolationTime;
        }

        public boolean isValid() {
            return bone.isValid();
        }
    }

    @Override
    protected Bound newState(AnimGraphBinding binding) {
        return new Bound(binding.skeleton().jointCount());
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        super.reset(instance);
        Bound s = state(instance);
        s.currentTargetLocation.set(0f, 0f, 0f);
        s.previousTargetLocation.set(0f, 0f, 0f);
        s.currentLookAtLocation.set(0f, 0f, 0f);
        s.accumulatedInterpolationTime = 0f;
    }

    @Override
    protected void initializeBoneReferences(Skeleton skeleton, Bound s) {
        s.bone.initialize(skeleton, boneToModify);
        s.target.initialize(skeleton, settings.lookAtTarget.name());
    }

    /** The bone, and — when one is named — the target: a named target the rig lacks is a pass-through, as Unreal's is. */
    @Override
    protected boolean isValidToEvaluate(Skeleton skeleton, Bound s) {
        return s.bone.isValid() && (settings.lookAtTarget.name().isEmpty() || s.target.isValid());
    }

    @Override
    protected void updateInternal(AnimGraphInstance instance, Bound s, float dt) {
        LookAtSettings settings = settings(s);
        lookAtLocation.eval(instance, s.location);
        s.accumulatedInterpolationTime =
                Math.max(0f, Math.min(s.accumulatedInterpolationTime + dt, settings.interpolationTime));
    }

    @Override
    protected void evaluateSkeletalControl(
            AnimGraphInstance instance,
            Skeleton skeleton,
            Bound s,
            ModelPose model,
            LocalPose local,
            BoneTransforms out) {
        LookAtSettings settings = settings(s);
        int joint = s.bone.index();
        Matrix4f bone = model.matrix(joint);
        bone.getTranslation(s.boneLocation);

        // the target in component space: an offset in the target bone's space, or a point in the world
        Vector3f target = s.targetCS.set(s.location);
        if (s.target.isValid()) {
            model.matrix(s.target.index()).transformPosition(target);
        } else {
            instance.rigToWorld().invertAffine(s.worldToRig).transformPosition(target);
        }

        // a target that moved past the threshold starts a new swing from the old one
        float threshold = settings.interpolationTriggerThreshold;
        if (target.distanceSquared(s.currentTargetLocation) > threshold * threshold) {
            if (s.accumulatedInterpolationTime >= settings.interpolationTime) {
                s.accumulatedInterpolationTime = 0f; // starting to move
            }
            s.previousTargetLocation.set(s.currentTargetLocation);
            s.currentTargetLocation.set(target);
        } else if (threshold == 0f) {
            s.currentTargetLocation.set(target);
        }
        if (settings.interpolationTime > 0f) {
            float alpha = s.accumulatedInterpolationTime / settings.interpolationTime;
            if (alpha < 1f) {
                float eased = settings.interpolationType.apply(alpha);
                s.currentLookAtLocation.set(s.previousTargetLocation).lerp(s.currentTargetLocation, eased);
            } else {
                s.currentLookAtLocation.set(s.currentTargetLocation);
            }
        } else {
            s.currentLookAtLocation.set(s.currentTargetLocation);
        }

        // the bone's axes in component space, and the turn that points the look-at one at the point
        Vector3f aim = settings.lookAtAxis.transformedAxis(bone, DEFAULT_LOOK_AT, s.aim);
        Vector3f up = settings.lookUpAxis.transformedAxis(bone, DEFAULT_LOOK_UP, s.up);
        IkMath.solveAim(
                s.boneLocation,
                s.currentLookAtLocation,
                aim,
                settings.useLookUpAxis,
                up,
                settings.lookAtClamp,
                s.delta,
                s.a,
                s.b);

        // ModifyPoseFromDeltaRotation: the delta in front of the bone's rotation
        bone.getTranslation(s.boneTranslation);
        bone.getUnnormalizedRotation(s.boneRotation).normalize();
        bone.getScale(s.boneScale);
        s.delta.mul(s.boneRotation, s.boneRotation).normalize();
        out.add(joint).translationRotateScale(s.boneTranslation, s.boneRotation, s.boneScale);
        s.delta.transform(s.aimAfter.set(aim));
    }

    // ---- for the gizmo and the tests

    public Bound bound(AnimGraphInstance instance) {
        return state(instance);
    }

    public String boneToModify() {
        return boneToModify;
    }

    public LookAtSettings settings() {
        return settings;
    }

    public Vector3f lastLocation(AnimGraphInstance instance, Vector3f dest) {
        return dest.set(state(instance).location);
    }
}

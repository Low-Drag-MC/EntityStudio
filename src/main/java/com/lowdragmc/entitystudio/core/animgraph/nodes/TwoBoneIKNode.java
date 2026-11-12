package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneControlSpace;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneReference;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.LimbChain;
import com.lowdragmc.entitystudio.core.animgraph.control.TwoBoneIKSettings;
import com.lowdragmc.entitystudio.core.ik.IkMath;
import com.lowdragmc.entitystudio.core.ik.TwoBoneIK;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Two Bone IK</b> — Unreal's {@code FAnimNode_TwoBoneIK} ({@code AnimNode_TwoBoneIK.cpp}): a
 * limb of two bones bent so its end reaches the effector, the joint pulled towards the joint
 * target. The arm reaching for a rail, the leg placed on a step.
 *
 * <p>Unreal's limb is the IK bone and its two parents. Ours can also be a shin and its parent with
 * the end at the shin's <b>tail</b>, for a rig whose leg has no ankle joint but a marker bone where
 * the tail is (doc 36 §4; {@link LimbChain}) — then only the two limb bones are written, and the
 * tail rides on the shin. Everything else is the port: the law-of-cosines solve
 * ({@link TwoBoneIK}), stretching, the twist taken back from the animation when
 * {@code allowTwist} is off, and the end bone's three ways of choosing a rotation.
 *
 * <p>⚠️ No joint limit: the knee folds backwards if the goal is behind it. Leg IK has the limit.
 */
public final class TwoBoneIKNode extends SkeletalControlNode<TwoBoneIKNode.Bound> {

    private final String ikBone;
    private final String lowerBone;
    private final TwoBoneIKSettings settings;
    private final VectorPin effectorLocation;
    private final VectorPin jointTargetLocation;

    public TwoBoneIKNode(
            Links links,
            String ikBone,
            String lowerBone,
            TwoBoneIKSettings settings,
            VectorPin effectorLocation,
            VectorPin jointTargetLocation,
            int stateSlot) {
        super(links, stateSlot);
        this.ikBone = ikBone;
        this.lowerBone = lowerBone;
        this.settings = settings;
        this.effectorLocation = effectorLocation;
        this.jointTargetLocation = jointTargetLocation;
    }

    public static final class Bound extends State {
        final LimbChain chain = new LimbChain();
        final BoneReference effectorBone = new BoneReference();
        final BoneReference jointTargetBone = new BoneReference();
        final Vector3f effectorPin = new Vector3f();
        final Vector3f jointTargetPin = new Vector3f();
        // the limb, decomposed
        final Vector3f rootPos = new Vector3f();
        final Quaternionf rootRot = new Quaternionf();
        final Vector3f rootScale = new Vector3f(1f);
        final Vector3f jointPos = new Vector3f();
        final Quaternionf jointRot = new Quaternionf();
        final Vector3f jointScale = new Vector3f(1f);
        final Vector3f endPos = new Vector3f();
        final Quaternionf endRot = new Quaternionf();
        final Vector3f endScale = new Vector3f(1f);
        final Quaternionf upperLocalRot = new Quaternionf();
        final Quaternionf lowerLocalRot = new Quaternionf();
        final Quaternionf endLocalRot = new Quaternionf();
        final Vector3f endLocalPos = new Vector3f();
        // the goals
        final Vector3f effector = new Vector3f();
        final Quaternionf effectorRot = new Quaternionf();
        final Vector3f jointTarget = new Vector3f();
        final Vector3f outJoint = new Vector3f();
        final Vector3f outEnd = new Vector3f();
        final TwoBoneIK.Scratch solver = new TwoBoneIK.Scratch();
        final Matrix4f m = new Matrix4f();
        final Matrix4f m2 = new Matrix4f();
        final Quaternionf parentRot = new Quaternionf();
        final Quaternionf localRot = new Quaternionf();
        final Quaternionf swing = new Quaternionf();
        final Quaternionf twist = new Quaternionf();
        final Quaternionf oldSwing = new Quaternionf();
        final Quaternionf oldTwist = new Quaternionf();
        final Vector3f axis = new Vector3f();
        /** Where the solve put the three joints, and where the joint target was — for the gizmo. */
        final Vector3f[] cachedJoints = {new Vector3f(), new Vector3f(), new Vector3f()};

        final Vector3f cachedJointTarget = new Vector3f();
        boolean solved;

        Bound(int jointCount) {
            super(jointCount);
        }

        public Vector3f cachedJoint(int i, Vector3f dest) {
            return dest.set(cachedJoints[i]);
        }

        public Vector3f cachedJointTarget(Vector3f dest) {
            return dest.set(cachedJointTarget);
        }

        public boolean hasSolved() {
            return solved;
        }

        public LimbChain chain() {
            return chain;
        }
    }

    @Override
    protected Bound newState(AnimGraphBinding binding) {
        return new Bound(binding.skeleton().jointCount());
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        super.reset(instance);
        state(instance).solved = false;
    }

    @Override
    protected void initializeBoneReferences(Skeleton skeleton, Bound state) {
        state.chain.resolve(skeleton, ikBone, lowerBone, 2, state.m, state.m2, state.scratch);
        state.effectorBone.initialize(skeleton, settings.effectorTarget.name());
        state.jointTargetBone.initialize(skeleton, settings.jointTarget.name());
    }

    @Override
    protected boolean isValidToEvaluate(Skeleton skeleton, Bound state) {
        if (state.chain.count < 3) {
            return false;
        }
        if (settings.effectorLocationSpace.needsBone() && !state.effectorBone.isValid()) {
            return false;
        }
        return !settings.jointTargetLocationSpace.needsBone() || state.jointTargetBone.isValid();
    }

    @Override
    protected void updateInternal(AnimGraphInstance instance, Bound state, float dt) {
        effectorLocation.eval(instance, state.effectorPin);
        jointTargetLocation.eval(instance, state.jointTargetPin);
    }

    @Override
    protected void evaluateSkeletalControl(
            AnimGraphInstance instance,
            Skeleton skeleton,
            Bound s,
            ModelPose model,
            LocalPose local,
            BoneTransforms out) {
        LimbChain chain = s.chain;
        int upper = chain.joint(2);
        int lower = chain.joint(1);
        int end = chain.joint(0);

        // the limb as the animation has it, in component space and in local
        decompose(model.matrix(upper), s.rootPos, s.rootRot, s.rootScale);
        decompose(model.matrix(lower), s.jointPos, s.jointRot, s.jointScale);
        local.getRotation(upper, s.upperLocalRot);
        local.getRotation(lower, s.lowerLocalRot);
        if (chain.footIsVirtual) {
            // the end is the shin's tail: where the marker sat relative to the shin at bind
            s.endPos.set(chain.tailLocal);
            model.matrix(lower).transformPosition(s.endPos);
            s.endRot.set(s.jointRot);
        } else {
            decompose(model.matrix(end), s.endPos, s.endRot, s.endScale);
            local.getRotation(end, s.endLocalRot);
            local.getTranslation(end, s.endLocalPos);
        }

        // the goals, into component space
        boolean effectorInBoneSpace = settings.effectorLocationSpace.needsBone();
        targetTransform(
                instance,
                skeleton,
                model,
                settings.effectorLocationSpace,
                s.effectorBone,
                s.effectorPin,
                s.effector,
                s.effectorRot,
                s);
        targetTransform(
                instance,
                skeleton,
                model,
                settings.jointTargetLocationSpace,
                s.jointTargetBone,
                s.jointTargetPin,
                s.jointTarget,
                null,
                s);

        TwoBoneIK.solve(
                s.rootPos,
                s.rootRot,
                s.jointPos,
                s.jointRot,
                s.endPos,
                s.jointTarget,
                s.effector,
                settings.allowStretching,
                settings.startStretchRatio,
                settings.maxStretchScale,
                s.outJoint,
                s.outEnd,
                s.solver);

        s.cachedJoints[0].set(s.rootPos);
        s.cachedJoints[1].set(s.jointPos);
        s.cachedJoints[2].set(s.endPos);
        s.cachedJointTarget.set(s.jointTarget);
        s.solved = true;

        if (!settings.allowTwist) {
            int upperParent = skeleton.joint(upper).parent();
            if (upperParent >= 0) {
                model.matrix(upperParent).getUnnormalizedRotation(s.parentRot).normalize();
                removeTwist(s, s.parentRot, s.rootRot, s.upperLocalRot);
            }
            removeTwist(s, s.rootRot, s.jointRot, s.lowerLocalRot);
        }

        out.add(upper).translationRotateScale(s.rootPos, s.rootRot, s.rootScale);
        out.add(lower).translationRotateScale(s.jointPos, s.jointRot, s.jointScale);
        if (!chain.footIsVirtual) {
            if (effectorInBoneSpace && settings.takeRotationFromEffectorSpace) {
                s.endRot.set(s.effectorRot);
            } else if (settings.maintainEffectorRelRot) {
                // ⚠️ The whole transform, not only the rotation: Unreal writes
                // {@code EndBoneCSTransform = EndBoneLocalTransform * LowerLimbCSTransform}
                // (AnimNode_TwoBoneIK.cpp:187), so the end bone hangs off the solved shin at the
                // length the animation gave it. Keeping the solved position instead only agreed
                // while the limb was not stretched — with AllowStretching on and the target out of
                // reach, Unreal's end bone stays short of the target and ours reached it.
                s.jointRot.mul(s.endLocalRot, s.endRot);
                s.endPos.set(s.endLocalPos).mul(s.jointScale);
                s.jointRot.transform(s.endPos).add(s.jointPos);
            }
            out.add(end).translationRotateScale(s.endPos, s.endRot, s.endScale);
        }
    }

    /**
     * {@code FAnimNode_TwoBoneIK::GetTargetTransform}: a pin's vector, in its space, as a
     * component-space position (and rotation, for the bone space that has one).
     */
    private static void targetTransform(
            AnimGraphInstance instance,
            Skeleton skeleton,
            ModelPose model,
            BoneControlSpace space,
            BoneReference bone,
            Vector3f offset,
            Vector3f outPos,
            Quaternionf outRot,
            Bound s) {
        switch (space) {
            case BoneSpace -> {
                Matrix4f boneMatrix = model.matrix(bone.index());
                boneMatrix.transformPosition(offset, outPos);
                if (outRot != null) {
                    boneMatrix.getUnnormalizedRotation(outRot).normalize();
                }
            }
            case ParentBoneSpace -> {
                int parent = skeleton.joint(bone.index()).parent();
                outPos.set(offset);
                if (parent >= 0) {
                    model.matrix(parent).transformPosition(outPos);
                }
                if (outRot != null) {
                    // ⚠️ The parent's own rotation, not the identity. Unreal composes the whole
                    // transform — {@code InOutBoneSpaceTM *= ParentTM} (AnimationRuntime.cpp:2560) —
                    // and the input rotation is the identity, so what comes out is the parent's.
                    // Left at the identity, TakeRotationFromEffectorSpace pinned the end bone to the
                    // rig's own axes instead of turning with the bone the target hangs from.
                    if (parent >= 0) {
                        model.matrix(parent).getUnnormalizedRotation(outRot).normalize();
                    } else {
                        outRot.identity();
                    }
                }
            }
            case WorldSpace -> {
                instance.rigToWorld().invertAffine(s.m).transformPosition(offset, outPos);
                if (outRot != null) {
                    outRot.identity();
                }
            }
            case ComponentSpace -> {
                outPos.set(offset);
                if (outRot != null) {
                    outRot.identity();
                }
            }
        }
    }

    /**
     * The {@code RemoveTwist} lambda: the bone's new swing about {@code twistAxis} with its
     * <b>old</b> twist — so a limb that was told not to twist keeps the twist the animation gave it.
     */
    private void removeTwist(Bound s, Quaternionf parentRot, Quaternionf inOutRot, Quaternionf originalLocalRot) {
        // local = inOut relative to parent
        s.localRot.set(parentRot).conjugate().mul(inOutRot);
        Vector3f axis = s.axis.set(settings.twistAxis);
        if (!IkMath.safeNormalize(axis)) {
            return;
        }
        IkMath.toSwingTwist(s.localRot, axis, s.swing, s.twist);
        s.swing.normalize();
        IkMath.toSwingTwist(originalLocalRot, axis, s.oldSwing, s.oldTwist);
        s.oldTwist.normalize();
        inOutRot.set(parentRot).mul(s.swing).mul(s.oldTwist).normalize();
    }

    private static void decompose(Matrix4f m, Vector3f t, Quaternionf q, Vector3f scale) {
        m.getTranslation(t);
        m.getUnnormalizedRotation(q).normalize();
        m.getScale(scale);
    }

    /** What the last solve did, for the gizmo and for tests. */
    public Bound solved(AnimGraphInstance instance) {
        return state(instance);
    }

    public String ikBone() {
        return ikBone;
    }

    public String lowerBone() {
        return lowerBone;
    }

    public TwoBoneIKSettings settings() {
        return settings;
    }
}

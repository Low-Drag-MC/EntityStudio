package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.AngularRangeLimit;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneReference;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.ik.AngularLimit;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Apply Limits</b> — Unreal's {@code FAnimNode_ApplyLimits} ({@code AnimNode_ApplyLimits.cpp}):
 * every listed bone held within a range of angles <b>of its bind pose</b>.
 *
 * <p>The one skeletal control that <b>subtracts</b> instead of adding. Everything else on this list
 * puts a bone somewhere; this one only refuses to let a bone go somewhere. Downstream of a solver
 * it is the knee that may not fold backwards, the neck that may not turn past the shoulder, the
 * finger a physics chain must not bend inside out.
 *
 * <p>⚠️ <b>It works in local space</b>, alone among these nodes: an angular limit is a statement
 * about a joint's own bend, and a component-space rotation carries every parent's turn with it.
 * The bone's local rotation is clamped and written back as component space for the base class,
 * which re-derives the local, carries the descendants and blends by alpha — which is exactly the
 * work Unreal does by hand here with two local poses and a {@code BlendTwoPosesTogether}.
 *
 * <p>⚠️⚠️ A bone the rig does not have is skipped, and a node whose bones are <b>all</b> missing
 * does not evaluate at all — Unreal's {@code IsValidToEvaluate} returns true if <i>any</i> one of
 * them resolves, so one bad name in a list of five does not silence the other four.
 */
public final class ApplyLimitsNode extends SkeletalControlNode<ApplyLimitsNode.Bound> {

    private final List<AngularRangeLimit> limits;

    public ApplyLimitsNode(Links links, List<AngularRangeLimit> limits, int stateSlot) {
        super(links, stateSlot);
        this.limits = List.copyOf(limits);
    }

    public static final class Bound extends State {
        BoneReference[] bones = new BoneReference[0];
        /** How many bones were actually clamped last frame — the gizmo-less node's liveness reading. */
        int clampedCount;

        final AngularLimit.Scratch scratch = new AngularLimit.Scratch();
        final Quaternionf rotation = new Quaternionf();
        final Quaternionf bind = new Quaternionf();
        final Vector3f min = new Vector3f();
        final Vector3f max = new Vector3f();
        final Vector3f translation = new Vector3f();
        final Vector3f scale = new Vector3f(1f);
        final Matrix4f local = new Matrix4f();
        final Matrix4f parentMatrix = new Matrix4f();
        /** Row indices in parent-first order — see {@code initializeBoneReferences}. */
        int[] order = new int[0];

        Bound(int jointCount) {
            super(jointCount);
        }

        /** How many of the listed bones the last evaluation actually had to pull back. */
        public int clampedCount() {
            return clampedCount;
        }
    }

    @Override
    protected Bound newState(AnimGraphBinding binding) {
        return new Bound(binding.skeleton().jointCount());
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        super.reset(instance);
        state(instance).clampedCount = 0;
    }

    @Override
    protected void initializeBoneReferences(Skeleton skeleton, Bound state) {
        if (state.bones.length != limits.size()) {
            state.bones = new BoneReference[limits.size()];
            for (int i = 0; i < state.bones.length; i++) {
                state.bones[i] = new BoneReference();
            }
            state.order = new int[limits.size()];
        }
        for (int i = 0; i < limits.size(); i++) {
            state.bones[i].initialize(skeleton, limits.get(i).bone.name());
            state.order[i] = i;
        }
        // ⚠️ Rows are processed PARENT FIRST, whatever order the author listed them in — see the
        // note in evaluateSkeletalControl. A joint's index is always above its parent's in this
        // skeleton, so sorting by index is sorting by depth.
        Integer[] byJoint = new Integer[limits.size()];
        for (int i = 0; i < byJoint.length; i++) {
            byJoint[i] = i;
        }
        Arrays.sort(
                byJoint,
                Comparator.comparingInt(i -> state.bones[i].isValid() ? state.bones[i].index() : Integer.MAX_VALUE));
        for (int i = 0; i < byJoint.length; i++) {
            state.order[i] = byJoint[i];
        }
    }

    @Override
    protected boolean isValidToEvaluate(Skeleton skeleton, Bound state) {
        for (BoneReference bone : state.bones) {
            if (bone.isValid()) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void evaluateSkeletalControl(
            AnimGraphInstance instance,
            Skeleton skeleton,
            Bound s,
            ModelPose model,
            LocalPose local,
            BoneTransforms out) {
        s.clampedCount = 0;
        for (int row = 0; row < limits.size(); row++) {
            int i = s.order[row];
            BoneReference reference = s.bones[i];
            if (!reference.isValid()) {
                continue;
            }
            int joint = reference.index();
            AngularRangeLimit limit = limits.get(i);
            local.getRotation(joint, s.rotation);
            // the bind rotation, which is what the range is measured from — Unreal reads the same
            // thing out of the bone container (GetRefPoseTransform)
            skeleton.bindTransform(joint, s.local).getUnnormalizedRotation(s.bind);
            s.bind.normalize();
            s.min.set(limit.limitMin).add(limit.offset);
            s.max.set(limit.limitMax).add(limit.offset);
            if (!AngularLimit.constrain(s.rotation, s.bind, s.min, s.max, s.scratch)) {
                continue;
            }
            s.clampedCount++;
            // Back to component space for the base class — on top of the parent's CLAMPED matrix
            // when this node has already clamped the parent.
            //
            // ⚠️⚠️⚠️ Not the animation's parent matrix. The base class re-derives each written
            // joint's local against its parent's FINAL matrix (SkeletalControlNode.writeBack), so
            // composing against the unclamped parent and then having that division undo it leaves
            // the child at exactly the angle it came in with: with a spine whose two bones are both
            // limited to 30° and both animated to 60°, the first clamps and the SECOND ROW DOES
            // NOTHING AT ALL. Measured, before this was a loop over `order`.
            local.getTranslation(joint, s.translation);
            local.getScale(joint, s.scale);
            s.local.translationRotateScale(s.translation, s.rotation, s.scale);
            int parent = skeleton.joint(joint).parent();
            int parentSlot = parent < 0 ? -1 : out.slot(parent);
            Matrix4f world = out.add(joint);
            if (parentSlot >= 0) {
                s.parentMatrix.set(out.transform(parentSlot)).mulAffine(s.local, world);
            } else if (parent >= 0) {
                model.matrix(parent).mulAffine(s.local, world);
            } else {
                world.set(s.local);
            }
        }
    }

    /** The rows this node was built with — for a test or an editor readout. */
    public List<AngularRangeLimit> limits() {
        return limits;
    }

    public Bound bound(AnimGraphInstance instance) {
        return state(instance);
    }
}

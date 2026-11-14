package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneControlSpace;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneReference;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneSpaces;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.ObserveBoneSettings;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Observe Bone — Unreal's {@code FAnimNode_ObserveBone}: reads one bone's transform out of the pose, in a chosen
 * space, and keeps it where the editor can show it. It moves nothing; the other skeletal controls are tuned by
 * watching a bone.
 *
 * <p>{@code ParentBoneSpace} is the bone's own local transform, what the animation authored. {@code BoneSpace} is the
 * bone relative to itself (identity), here because Unreal's enum has it; it says something only with
 * {@code relativeToRefPose} on. That switch is copied exactly from Unreal, including the oddity that it divides out the
 * bone's local reference transform whatever the display space, so it reads cleanly only in {@code ParentBoneSpace}.
 */
public final class ObserveBoneNode extends SkeletalControlNode<ObserveBoneNode.Observed> {

    private final String bone;
    private final BoneControlSpace displaySpace;
    private final boolean relativeToRefPose;

    public ObserveBoneNode(Links links, String bone, ObserveBoneSettings settings, int stateSlot) {
        super(links, stateSlot);
        this.bone = bone;
        this.displaySpace = settings.displaySpace;
        this.relativeToRefPose = settings.relativeToRefPose;
    }

    /** The bone, resolved, and what was last read off it. */
    public static final class Observed extends State {
        final BoneReference bone = new BoneReference();
        private final Vector3f translation = new Vector3f();
        private final Quaternionf rotation = new Quaternionf();
        private final Vector3f scale = new Vector3f(1f);
        private final Matrix4f transform = new Matrix4f();
        private final Matrix4f reference = new Matrix4f();
        /** Whether anything has been read since the last reset — the editor shows dashes until then. */
        private boolean observed;

        Observed(int jointCount) {
            super(jointCount);
        }

        public Vector3f translation(Vector3f dest) {
            return dest.set(translation);
        }

        public Quaternionf rotation(Quaternionf dest) {
            return dest.set(rotation);
        }

        public Vector3f scale(Vector3f dest) {
            return dest.set(scale);
        }

        public boolean hasObserved() {
            return observed;
        }

        public int jointIndex() {
            return bone.index();
        }
    }

    @Override
    protected Observed newState(AnimGraphBinding binding) {
        return new Observed(binding.skeleton().jointCount());
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        super.reset(instance);
        state(instance).observed = false;
    }

    @Override
    protected void initializeBoneReferences(Skeleton skeleton, Observed state) {
        state.bone.initialize(skeleton, bone);
    }

    @Override
    protected boolean isValidToEvaluate(Skeleton skeleton, Observed state) {
        return state.bone.isValid();
    }

    @Override
    protected void evaluateSkeletalControl(
            AnimGraphInstance instance,
            Skeleton skeleton,
            Observed state,
            ModelPose model,
            LocalPose local,
            BoneTransforms out) {
        int joint = state.bone.index();
        Matrix4f transform = state.transform.set(model.matrix(joint));
        BoneSpaces.toBoneSpace(instance.rigToWorld(), skeleton, model, transform, joint, displaySpace, state.scratch);
        if (relativeToRefPose) {
            // GetRelativeTransform(ref) — ref⁻¹ × transform in our convention
            AffineInverse.of(skeleton.bindTransform(joint, state.reference), state.scratch)
                    .mulAffine(transform, transform);
        }
        transform.getTranslation(state.translation);
        Rotations.of(transform, state.rotation).normalize();
        transform.getScale(state.scale);
        state.observed = true;
    }

    /** What the last evaluation read, for the editor's readout and the gizmo. */
    public Observed observed(AnimGraphInstance instance) {
        return state(instance);
    }

    public String bone() {
        return bone;
    }

    public BoneControlSpace displaySpace() {
        return displaySpace;
    }

    public boolean relativeToRefPose() {
        return relativeToRefPose;
    }
}

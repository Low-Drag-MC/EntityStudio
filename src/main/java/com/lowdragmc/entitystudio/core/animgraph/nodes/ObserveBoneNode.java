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
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Observe Bone</b> — Unreal's {@code FAnimNode_ObserveBone} ({@code AnimNode_ObserveBone.cpp}):
 * reads one bone's transform out of the pose, in a chosen space, and keeps it where the editor can
 * show it. It moves nothing.
 *
 * <p>The first skeletal control on purpose. Every other one is tuned by watching a bone — "where is
 * the foot, in which space, and how far is that from the bind pose" — and until this existed the
 * only way to know was to add a print statement. Thirty lines in Unreal, and the same here.
 *
 * <p>Two of the four spaces need a word. {@code ParentBoneSpace} is the bone's own local transform,
 * which is what the animation authored. {@code BoneSpace} is the bone relative to itself — identity
 * — and is here because Unreal's enum has it; it starts saying something once
 * {@code relativeToRefPose} is on. That switch is copied exactly as Unreal has it, including the
 * oddity that it divides out the bone's <b>local</b> reference transform whatever the display space
 * ({@code .cpp:47-51}), so it reads cleanly only in {@code ParentBoneSpace}.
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
            skeleton.bindTransform(joint, state.reference)
                    .invertAffine(state.scratch)
                    .mulAffine(transform, transform);
        }
        transform.getTranslation(state.translation);
        transform.getUnnormalizedRotation(state.rotation).normalize();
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

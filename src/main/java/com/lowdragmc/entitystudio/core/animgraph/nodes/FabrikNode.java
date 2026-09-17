package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneControlSpace;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneReference;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneRotationSource;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneSpaces;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.FabrikSettings;
import com.lowdragmc.entitystudio.core.ik.Fabrik;
import com.lowdragmc.entitystudio.core.ik.IkMath;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>FABRIK</b> — Unreal's {@code FAnimNode_Fabrik} ({@code AnimNode_Fabrik.cpp}): a chain of
 * <b>any</b> length from a root bone to a tip bone, pulled onto an effector. A tail reaching for a
 * point, a tentacle, a neck, a spider's leg of four joints — everything Two Bone IK cannot do
 * because it is exactly two bones, and everything Leg IK does not do because a leg has a knee.
 *
 * <p>The solve is position-only ({@link Fabrik}); the rotations are rebuilt here, from how each
 * bone's direction to its child changed. ⚠️ <b>The "before" direction is read from the incoming
 * pose</b>, not from the bone already written this frame — every bone's delta is measured against
 * the animation, and measuring against a neighbour that has just moved compounds the error down
 * the chain.
 *
 * <p>⚠️⚠️ <b>Zero-length bones never enter the chain.</b> A bone sitting exactly on its parent has
 * no direction and no length to preserve; FABRIK would divide by its length. It rides its parent
 * link instead, taking its position and the same delta rotation — which is what makes a rig with
 * twist bones or helper joints in the chain solve at all.
 *
 * <p>⚠️⚠️⚠️ <b>Not the FABRIK inside Leg IK.</b> Unreal ships two and so do we: {@code IKChain}'s
 * averages a forward and a backward pull and constrains minimum angles (a knee must not fold
 * through itself); this node exposes the plain algorithm, which is what a tail wants.
 */
public final class FabrikNode extends SkeletalControlNode<FabrikNode.Bound> {

    private final String tipBone;
    private final String rootBone;
    private final FabrikSettings settings;
    private final VectorPin effectorLocation;

    public FabrikNode(Links links, String tipBone, String rootBone, FabrikSettings settings,
                      VectorPin effectorLocation, int stateSlot) {
        super(links, stateSlot);
        this.tipBone = tipBone;
        this.rootBone = rootBone;
        this.settings = settings;
        this.effectorLocation = effectorLocation;
    }

    public static final class Bound extends State implements SolvedChain {
        /** The bones of the chain, root first — every one of them, zero-length included. */
        int[] bones = new int[0];
        int boneCount;
        /** For each bone, the chain link it belongs to; a zero-length bone shares its parent's. */
        int[] linkOf = new int[0];
        /** For each chain link, the first bone that owns it. */
        int[] boneOfLink = new int[0];
        /** The incoming pose, which every delta is measured against. */
        Vector3f[] sourcePos = new Vector3f[0];
        Vector3f[] pos = new Vector3f[0];
        Quaternionf[] rot = new Quaternionf[0];
        Vector3f[] scale = new Vector3f[0];

        final Fabrik.Chain chain = new Fabrik.Chain();
        final BoneReference effectorBone = new BoneReference();
        final Vector3f effectorPin = new Vector3f();
        final Vector3f effector = new Vector3f();
        final Quaternionf effectorRot = new Quaternionf();
        boolean solved;
        /**
         * Whether the node ran this frame at all.
         *
         * <p>⚠️ Not {@link #hasSolved()}: a chain whose tip is already on its goal solves nothing
         * and is perfectly valid to draw. A gizmo that gated on "moved" would blink off exactly
         * when the chain is where it was asked to be.
         */
        boolean evaluated;

        // scratch
        final Vector3f oldDir = new Vector3f();
        final Vector3f newDir = new Vector3f();
        final Quaternionf delta = new Quaternionf();
        final Quaternionf localRot = new Quaternionf();
        final Vector3f localPos = new Vector3f();
        final Matrix4f m = new Matrix4f();
        final Matrix4f m2 = new Matrix4f();

        Bound(int jointCount) {
            super(jointCount);
        }

        /** How many bones the chain spans, or 0 when it did not resolve. */
        @Override
        public int boneCount() {
            return boneCount;
        }

        /** Whether the last evaluation actually moved anything — a reading, not a liveness gate. */
        public boolean hasSolved() {
            return solved;
        }

        /** Whether this node evaluated this frame — what a gizmo must ask before drawing. */
        @Override
        public boolean hasEvaluated() {
            return evaluated;
        }

        /** The solved component-space position of the chain's {@code index}-th bone, root first. */
        @Override
        public Vector3f bonePosition(int index, Vector3f dest) {
            return dest.set(pos[index]);
        }

        /** Where the effector ended up, component space. */
        @Override
        public Vector3f effector(Vector3f dest) {
            return dest.set(effector);
        }

        void size(int count) {
            if (bones.length >= count) {
                return;
            }
            bones = new int[count];
            linkOf = new int[count];
            boneOfLink = new int[count];
            sourcePos = new Vector3f[count];
            pos = new Vector3f[count];
            rot = new Quaternionf[count];
            scale = new Vector3f[count];
            for (int i = 0; i < count; i++) {
                sourcePos[i] = new Vector3f();
                pos[i] = new Vector3f();
                rot[i] = new Quaternionf();
                scale[i] = new Vector3f(1f);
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
        Bound state = state(instance);
        state.solved = false;
        state.evaluated = false;
    }

    /**
     * Walks from the tip up to the root, as Unreal does, and keeps the bones root-first.
     *
     * <p>A tip that is not a descendant of the root leaves the chain empty — Unreal's
     * {@code IsValidToEvaluate} asks {@code BoneIsChildOf} for the same reason, and its own walk
     * would otherwise run off the top of the skeleton.
     */
    @Override
    protected void initializeBoneReferences(Skeleton skeleton, Bound state) {
        state.boneCount = 0;
        state.effectorBone.initialize(skeleton, settings.effectorTarget.name());
        int tip = tipBone.isEmpty() ? -1 : skeleton.indexOf(tipBone);
        int root = rootBone.isEmpty() ? -1 : skeleton.indexOf(rootBone);
        int depth = skeleton.chainLength(tip, root);   // 0 if the tip is not below the root
        if (depth == 0) {
            return;
        }
        state.size(depth);
        skeleton.fillChain(tip, depth, state.bones);
        state.boneCount = depth;
    }

    @Override
    protected boolean isValidToEvaluate(Skeleton skeleton, Bound state) {
        if (state.boneCount < 2 || settings.precision <= 0f) {
            return false;
        }
        return !settings.effectorTransformSpace.needsBone() || state.effectorBone.isValid();
    }

    @Override
    protected void updateInternal(AnimGraphInstance instance, Bound state, float dt) {
        effectorLocation.eval(instance, state.effectorPin);
    }

    @Override
    protected void evaluateSkeletalControl(AnimGraphInstance instance, Skeleton skeleton, Bound s,
                                           ModelPose model, LocalPose local, BoneTransforms out) {
        // the effector pin, in whatever frame it was given, as a component-space transform
        s.m.translation(s.effectorPin);
        BoneSpaces.toComponentSpace(instance.rigToWorld(), skeleton, model, s.m,
                s.effectorBone.index(), settings.effectorTransformSpace, s.m2);
        s.m.getTranslation(s.effector);
        s.m.getUnnormalizedRotation(s.effectorRot).normalize();

        // the chain as the animation has it
        for (int i = 0; i < s.boneCount; i++) {
            Matrix4f matrix = model.matrix(s.bones[i]);
            matrix.getTranslation(s.sourcePos[i]);
            matrix.getUnnormalizedRotation(s.rot[i]).normalize();
            matrix.getScale(s.scale[i]);
            s.pos[i].set(s.sourcePos[i]);
        }

        s.chain.clear();
        s.linkOf[0] = 0;
        s.boneOfLink[0] = 0;
        s.chain.add(s.sourcePos[0], 0f);
        for (int i = 1; i < s.boneCount; i++) {
            float length = s.sourcePos[i].distance(s.sourcePos[i - 1]);
            if (length > IkMath.KINDA_SMALL) {
                s.boneOfLink[s.chain.count()] = i;
                s.linkOf[i] = s.chain.count();
                s.chain.add(s.sourcePos[i], length);
            } else {
                // zero length: rides its parent's link, position and delta rotation alike
                s.linkOf[i] = s.chain.count() - 1;
            }
        }

        s.evaluated = true;
        s.solved = Fabrik.solve(s.chain, s.effector, settings.precision, settings.maxIterations);
        if (s.solved) {
            for (int i = 0; i < s.boneCount; i++) {
                s.pos[i].set(s.chain.position(s.linkOf[i]));
            }
            // and the rotations, from how each link's direction to its child changed
            for (int link = 0; link < s.chain.count() - 1; link++) {
                int from = s.boneOfLink[link];
                int to = s.boneOfLink[link + 1];
                s.oldDir.set(s.sourcePos[to]).sub(s.sourcePos[from]);
                s.newDir.set(s.chain.position(link + 1)).sub(s.chain.position(link));
                if (!IkMath.safeNormalize(s.oldDir) || !IkMath.safeNormalize(s.newDir)) {
                    continue;
                }
                // ⚠️ The shortest rotation between the two directions, NOT Unreal's
                // {@code FQuat(cross.GetSafeNormal(), acos(dot))}. The two agree everywhere except
                // where the directions are exactly opposite — the cross product is then zero, its
                // safe normal is zero, and the quaternion that comes out turns the bone by nothing
                // at all. That case is not exotic: it is a chain being straightened toward a goal
                // on the far side of its root, and it left the tip half a bone behind the rest of
                // the chain (measured, on a tail told to point straight up while hanging down).
                s.delta.rotationTo(s.oldDir, s.newDir);
                for (int i = 0; i < s.boneCount; i++) {
                    if (s.linkOf[i] == link) {
                        s.delta.mul(s.rot[i], s.rot[i]);
                        s.rot[i].normalize();
                    }
                }
            }
        }

        // the tip's rotation is its own question — the chain says where it is, not which way it faces
        int tip = s.boneCount - 1;
        switch (settings.effectorRotationSource) {
            case KeepLocalSpaceRotation -> {
                // as Unreal writes it: the tip's local transform on top of its parent's SOLVED one
                local.getRotation(s.bones[tip], s.localRot);
                local.getTranslation(s.bones[tip], s.localPos);
                s.rot[tip - 1].mul(s.localRot, s.rot[tip]).normalize();
                s.pos[tip].set(s.localPos).mul(s.scale[tip - 1]);
                s.rot[tip - 1].transform(s.pos[tip]).add(s.pos[tip - 1]);
            }
            case CopyFromTarget -> s.rot[tip].set(s.effectorRot);
            case KeepComponentSpaceRotation -> {
                // deliberately nothing: the rotation it came in with is the answer
            }
        }

        for (int i = 0; i < s.boneCount; i++) {
            out.add(s.bones[i]).translationRotateScale(s.pos[i], s.rot[i], s.scale[i]);
        }
    }

    /** The chain, for a gizmo or a test that wants to say which bones this node owns. */
    public String tipBone() {
        return tipBone;
    }

    public String rootBone() {
        return rootBone;
    }

    public FabrikSettings settings() {
        return settings;
    }

    public Bound bound(AnimGraphInstance instance) {
        return state(instance);
    }
}

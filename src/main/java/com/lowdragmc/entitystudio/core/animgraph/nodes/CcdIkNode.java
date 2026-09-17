package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneControlSpace;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneReference;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneSpaces;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.CcdIkSettings;
import com.lowdragmc.entitystudio.core.ik.CcdIk;
import com.lowdragmc.entitystudio.core.ik.IkMath;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>CCDIK</b> — Unreal's {@code FAnimNode_CCDIK} ({@code AnimNode_CCDIK.cpp}): a chain of any
 * length turned joint by joint until its tip reaches an effector, with a <b>per-joint angle
 * limit</b>.
 *
 * <p>The other any-length solver beside {@link FabrikNode}, and the choice between them is a
 * choice of feel. FABRIK drags positions and the whole chain flows toward the goal; CCDIK turns
 * joints one at a time from the tip down, so the end of the chain does most of the work and the
 * base barely moves — a finger, a gun arm, a turret. And only this one can be told how far each
 * joint may turn, because only this one is <i>made</i> of joint rotations.
 *
 * <p>⚠️ Zero-length bones stay out of the chain and inherit their parent link's whole transform,
 * as they do in FABRIK — a bone on top of its parent has no direction to turn toward anything.
 */
public final class CcdIkNode extends SkeletalControlNode<CcdIkNode.Bound> {

    private final String tipBone;
    private final String rootBone;
    private final CcdIkSettings settings;
    private final VectorPin effectorLocation;

    public CcdIkNode(Links links, String tipBone, String rootBone, CcdIkSettings settings,
                     VectorPin effectorLocation, int stateSlot) {
        super(links, stateSlot);
        this.tipBone = tipBone;
        this.rootBone = rootBone;
        this.settings = settings;
        this.effectorLocation = effectorLocation;
    }

    public static final class Bound extends State {
        int[] bones = new int[0];
        int boneCount;
        /** For each bone, the chain link it belongs to; a zero-length bone shares its parent's. */
        int[] linkOf = new int[0];
        Trs[] source = new Trs[0];
        Trs[] solved = new Trs[0];

        final CcdIk.Chain chain = new CcdIk.Chain();
        final CcdIk.Scratch scratch = new CcdIk.Scratch();
        final BoneReference effectorBone = new BoneReference();
        final Vector3f effectorPin = new Vector3f();
        final Vector3f effector = new Vector3f();
        float[] limits;
        boolean solvedThisFrame;

        final Trs local = new Trs();
        final Trs scratchTrs = new Trs();
        final Matrix4f m = new Matrix4f();
        final Matrix4f m2 = new Matrix4f();
        final Vector3f scale = new Vector3f(1f);
        final Quaternionf rotation = new Quaternionf();

        Bound(int jointCount) {
            super(jointCount);
        }

        public int boneCount() {
            return boneCount;
        }

        public boolean hasSolved() {
            return solvedThisFrame;
        }

        /** The solved component-space position of the chain's {@code index}-th bone, root first. */
        public Vector3f bonePosition(int index, Vector3f dest) {
            return dest.set(solved[index].translation);
        }

        public Vector3f effector(Vector3f dest) {
            return dest.set(effector);
        }

        void size(int count) {
            if (bones.length >= count) {
                return;
            }
            bones = new int[count];
            linkOf = new int[count];
            source = new Trs[count];
            solved = new Trs[count];
            for (int i = 0; i < count; i++) {
                source[i] = new Trs();
                solved[i] = new Trs();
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
        state(instance).solvedThisFrame = false;
    }

    @Override
    protected void initializeBoneReferences(Skeleton skeleton, Bound state) {
        state.boneCount = 0;
        state.limits = settings.parsedRotationLimits();
        state.effectorBone.initialize(skeleton, settings.effectorTarget.name());
        int tip = tipBone.isEmpty() ? -1 : skeleton.indexOf(tipBone);
        int root = rootBone.isEmpty() ? -1 : skeleton.indexOf(rootBone);
        if (tip < 0 || root < 0) {
            return;
        }
        int depth = 0;
        for (int at = tip; at >= 0; at = skeleton.joint(at).parent()) {
            depth++;
            if (at == root) {
                break;
            }
            if (skeleton.joint(at).parent() < 0) {
                return;   // the tip is not below the root
            }
        }
        state.size(depth);
        int index = depth;
        for (int at = tip; index > 0; at = skeleton.joint(at).parent()) {
            state.bones[--index] = at;
        }
        state.boneCount = depth;
    }

    @Override
    protected boolean isValidToEvaluate(Skeleton skeleton, Bound state) {
        if (state.boneCount < 3 || settings.precision <= 0f) {
            return false;
        }
        return !needsBone(settings.effectorLocationSpace) || state.effectorBone.isValid();
    }

    private static boolean needsBone(BoneControlSpace space) {
        return space == BoneControlSpace.ParentBoneSpace || space == BoneControlSpace.BoneSpace;
    }

    @Override
    protected void updateInternal(AnimGraphInstance instance, Bound state, float dt) {
        effectorLocation.eval(instance, state.effectorPin);
    }

    @Override
    protected void evaluateSkeletalControl(AnimGraphInstance instance, Skeleton skeleton, Bound s,
                                           ModelPose model, LocalPose local, BoneTransforms out) {
        s.m.translation(s.effectorPin);
        BoneSpaces.toComponentSpace(instance.rigToWorld(), skeleton, model, s.m,
                s.effectorBone.index(), settings.effectorLocationSpace, s.m2);
        s.m.getTranslation(s.effector);

        for (int i = 0; i < s.boneCount; i++) {
            s.source[i].set(model.matrix(s.bones[i]));
            s.solved[i].set(s.source[i]);
        }

        // the chain: non-zero-length bones only, each carrying its transform relative to the
        // PREVIOUS LINK — which is its parent unless zero-length bones were skipped between them
        s.chain.clear();
        s.linkOf[0] = 0;
        s.local.identity();
        s.chain.add(s.source[0], s.local);
        int lastLink = 0;
        for (int i = 1; i < s.boneCount; i++) {
            float length = s.source[i].translation.distance(s.source[i - 1].translation);
            if (length > IkMath.KINDA_SMALL) {
                s.local.relative(s.source[i], s.source[lastLink], s.scratchTrs);
                s.linkOf[i] = s.chain.count();
                s.chain.add(s.source[i], s.local);
                lastLink = i;
            } else {
                s.linkOf[i] = s.chain.count() - 1;
            }
        }

        s.solvedThisFrame = CcdIk.solve(s.chain, s.effector, settings.precision, settings.maxIterations,
                settings.startFromTail, settings.enableRotationLimit, s.limits, s.scratch);
        if (s.solvedThisFrame) {
            // ⚠️ the WHOLE transform, not the position: this solver produces rotations, and a
            // zero-length child takes its parent link's transform entire (Unreal assigns the same
            // FTransform to both)
            for (int i = 0; i < s.boneCount; i++) {
                s.solved[i].set(s.chain.transform(s.linkOf[i]));
            }
        }

        for (int i = 0; i < s.boneCount; i++) {
            model.matrix(s.bones[i]).getScale(s.scale);
            s.rotation.set(s.solved[i].rotation).normalize();
            out.add(s.bones[i]).translationRotateScale(s.solved[i].translation, s.rotation, s.scale);
        }
    }

    public String tipBone() {
        return tipBone;
    }

    public String rootBone() {
        return rootBone;
    }

    public CcdIkSettings settings() {
        return settings;
    }

    public Bound bound(AnimGraphInstance instance) {
        return state(instance);
    }
}

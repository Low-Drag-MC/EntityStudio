package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneReference;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.LegIKDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.LegIKSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.LimbChain;
import com.lowdragmc.entitystudio.core.ik.IKChain;
import com.lowdragmc.entitystudio.core.ik.IkMath;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Leg IK</b> — Unreal's {@code FAnimNode_LegIK} ({@code AnimNode_LegIK.cpp}): every leg of a
 * character bent so its foot lands on its IK bone. The node the foot placement of doc 36 ends in,
 * and the one that knows a knee from an elbow: a minimum angle so the leg never folds onto itself,
 * a remembered bend direction for the frames the leg is too straight to say which way it bends,
 * soft IK so the knee does not pop at full extension, and a twist correction that turns the leg
 * to match the IK foot's facing.
 *
 * <p>The goal of each leg is <b>a bone in the pose</b>: nothing here reads the ground. Per leg, in
 * Unreal's order: orient the whole leg from the hip towards the goal, reach with the chain solver
 * ({@link IKChain}), correct the knee twist, and give the FK foot the IK foot's rotation.
 *
 * <p>A leg with fewer than three joints is dropped at bind time, as Unreal drops it — but a leg
 * whose foot is the shin's tail counts that tail as a joint ({@link LimbChain}), which is how a
 * two-joint rig gets a leg here at all. ⚠️ Such a leg gets <b>no knee twist correction</b>, whatever
 * its definition says: the correction turns the leg about hip→foot until the FK foot faces the
 * way the IK foot does, and with no foot bone there is no FK facing — the shin's forward axis runs
 * down the shin, the marker's is whatever the rigger left — so the turn is by an angle that means
 * nothing, up to a half turn. That was hf_man walking with its knees bent backwards (doc 36 §9.6).
 */
public final class LegIKNode extends SkeletalControlNode<LegIKNode.Bound> {

    private final LegIKSettings settings;
    private final List<LegIKDefinition> legs;

    public LegIKNode(
            Links links, LegIKSettings settings, SettingsPins pins, List<LegIKDefinition> legs, int stateSlot) {
        super(links, settings, pins, stateSlot);
        this.settings = settings;
        this.legs = List.copyOf(legs);
    }

    /** One leg, resolved — Unreal's {@code FAnimLegIKData}. */
    public static final class Leg {
        final LegIKDefinition definition;
        final LimbChain chain = new LimbChain();
        final BoneReference ikFoot = new BoneReference();
        int twistCurve = -1;
        /** How many joints the chain has this binding, 0 when it did not resolve. */
        int numBones;
        // component-space transforms, foot first, root last — FKLegBoneTransforms
        Vector3f[] pos = new Vector3f[0];
        Quaternionf[] rot = new Quaternionf[0];
        Vector3f[] scale = new Vector3f[0];
        final Vector3f ikFootPos = new Vector3f();
        final Quaternionf ikFootRot = new Quaternionf();
        final Vector3f ikFootScale = new Vector3f(1f, 1f, 1f);
        /**
         * Whether the marker the virtual foot is measured from hangs off the leg's own lower bone — a foot that is its
         * own IK goal (the snow sword's), where hf_man's marker is the pelvis's sibling. See {@code evaluateSkeletalControl}.
         */
        boolean markerCarried;

        final IKChain ikChain = new IKChain();
        float twistOffsetDegrees;
        boolean modified;

        Leg(LegIKDefinition definition) {
            this.definition = definition;
        }

        public int numBones() {
            return numBones;
        }

        public Vector3f position(int link, Vector3f dest) {
            return dest.set(pos[link]);
        }

        public Vector3f ikFoot(Vector3f dest) {
            return dest.set(ikFootPos);
        }

        public boolean wasModified() {
            return modified;
        }

        public LegIKDefinition definition() {
            return definition;
        }
    }

    public static final class Bound extends State {
        final Leg[] legs;
        // scratch
        final Vector3f a = new Vector3f();
        final Vector3f b = new Vector3f();
        final Vector3f c = new Vector3f();
        final Vector3f d = new Vector3f();
        final Vector3f hinge = new Vector3f();
        final Quaternionf q = new Quaternionf();
        final Matrix4f m = new Matrix4f();
        final Matrix4f m2 = new Matrix4f();
        Vector3f[] positions = new Vector3f[0];

        Bound(int jointCount, List<LegIKDefinition> definitions) {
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
    }

    @Override
    protected Bound newState(AnimGraphBinding binding) {
        return new Bound(binding.skeleton().jointCount(), legs);
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        super.reset(instance);
        for (Leg leg : state(instance).legs) {
            leg.modified = false;
            String curve = leg.definition.twistOffsetCurveName;
            leg.twistCurve = curve.isEmpty() ? -1 : instance.internCurve(curve);
        }
    }

    @Override
    protected void initializeBoneReferences(Skeleton skeleton, Bound state) {
        int longest = 0;
        for (Leg leg : state.legs) {
            LegIKDefinition def = leg.definition;
            leg.ikFoot.initialize(skeleton, def.ikFootBone.name());
            boolean resolved = leg.chain.resolve(
                    skeleton,
                    def.fkFootBone.name(),
                    def.lowerBone.name(),
                    Math.max(def.numBonesInLimb, 1),
                    state.m,
                    state.m2,
                    state.scratch);
            // at least three joints — hip, knee and foot — or the leg is dropped (.cpp:889)
            leg.numBones = resolved && leg.ikFoot.isValid() && leg.chain.count >= 3 ? leg.chain.count : 0;
            leg.markerCarried = leg.numBones > 0
                    && leg.chain.footIsVirtual
                    && skeleton.joint(leg.chain.marker).parent() == leg.chain.lower();
            if (leg.pos.length < leg.numBones) {
                leg.pos = vectors(leg.numBones);
                leg.rot = new Quaternionf[leg.numBones];
                for (int i = 0; i < leg.numBones; i++) {
                    leg.rot[i] = new Quaternionf();
                }
                leg.scale = vectors(leg.numBones);
            }
            longest = Math.max(longest, leg.numBones);
        }
        if (state.positions.length < longest) {
            state.positions = vectors(longest);
        }
    }

    private static Vector3f[] vectors(int count) {
        Vector3f[] array = new Vector3f[count];
        for (int i = 0; i < count; i++) {
            array[i] = new Vector3f();
        }
        return array;
    }

    @Override
    protected boolean isValidToEvaluate(Skeleton skeleton, Bound state) {
        for (Leg leg : state.legs) {
            if (leg.numBones > 0) {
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
        for (Leg leg : s.legs) {
            if (leg.numBones == 0) {
                continue;
            }
            initializeTransforms(leg, model);
            leg.twistOffsetDegrees = leg.twistCurve >= 0 ? instance.curveValue(leg.twistCurve) : 0f;

            // rotate the hip so the foot aligns with the effector
            boolean oriented = orientLegTowardsIK(leg, s);
            // expand / compress the leg so the foot reaches the effector
            boolean reached = doLegReachIK(leg, s);
            // adjust the knee's twist — ⚠️ only with a foot bone to twist towards. On a rig whose leg
            // ends at the shin's tail there is no foot: the "FK foot" is the shin, whose forward axis
            // runs down the shin itself, and the "IK foot" is a marker with whatever orientation the
            // rigger left on it. Aligning those two turns the whole leg about hip→foot by an angle
            // that means nothing — up to a half turn, which is a knee bent the wrong way.
            boolean twisted =
                    leg.definition.enableKneeTwistCorrection && !leg.chain.footIsVirtual && adjustKneeTwist(leg, s);

            boolean modified = oriented || reached || twisted;
            // the FK foot takes the IK foot's rotation — when there is a foot bone to give it to
            if (!leg.chain.footIsVirtual && (modified || !leg.rot[0].equals(leg.ikFootRot, 1e-6f))) {
                leg.rot[0].set(leg.ikFootRot);
                modified = true;
            }
            leg.modified = modified;
            if (modified) {
                for (int i = 0; i < leg.numBones; i++) {
                    int joint = leg.chain.joint(i);
                    if (joint >= 0) {
                        out.add(joint).translationRotateScale(leg.pos[i], leg.rot[i], leg.scale[i]);
                    }
                }
            }
            // ⚠️ A marker the lower bone carries is the foot itself, and whatever wrote it as a goal (Stride Warping,
            // Foot Placement) wrote it in the rig's space, so its own offset from the shin no longer is the bind's. The
            // solve puts the shin's bind tail on the goal; left as it was, the foot hangs off that tail by the offset
            // it
            // was written at — short of its goal, by as much as the warp shortened the leg. So it goes on the solved
            // tail, with the goal's rotation, which is what Unreal's FK foot takes from its IK foot.
            if (leg.markerCarried) {
                out.add(leg.chain.marker).translationRotateScale(leg.pos[0], leg.ikFootRot, leg.ikFootScale);
            }
        }
    }

    /** {@code FAnimLegIKData::InitializeTransforms}: the IK foot and the FK leg out of the pose. */
    private static void initializeTransforms(Leg leg, ModelPose model) {
        decompose(model.matrix(leg.ikFoot.index()), leg.ikFootPos, leg.ikFootRot, leg.ikFootScale);
        for (int i = 0; i < leg.numBones; i++) {
            int joint = leg.chain.joint(i);
            if (joint >= 0) {
                decompose(model.matrix(joint), leg.pos[i], leg.rot[i], leg.scale[i]);
            }
        }
        if (leg.chain.footIsVirtual) {
            // the foot is the shin's tail, carried by the shin
            leg.pos[0].set(leg.chain.tailLocal);
            model.matrix(leg.chain.joint(1)).transformPosition(leg.pos[0]);
            leg.rot[0].set(leg.rot[1]);
            leg.scale[0].set(leg.scale[1]);
        }
    }

    /** {@code OrientLegTowardsIK}: the whole leg turned about the hip so the FK foot points at the IK foot. */
    private static boolean orientLegTowardsIK(Leg leg, Bound s) {
        Vector3f hip = leg.pos[leg.numBones - 1];
        Vector3f initialDir = s.a.set(leg.pos[0]).sub(hip);
        Vector3f targetDir = s.b.set(leg.ikFootPos).sub(hip);
        IkMath.safeNormalize(initialDir);
        IkMath.safeNormalize(targetDir);
        return rotateLegByDeltaNormals(initialDir, targetDir, leg, s);
    }

    private static boolean rotateLegByDeltaNormals(Vector3f initialDir, Vector3f targetDir, Leg leg, Bound s) {
        if (initialDir.lengthSquared() == 0f || IkMath.nearlyEqual(initialDir, targetDir, IkMath.KINDA_SMALL)) {
            return false;
        }
        IkMath.findBetweenNormals(initialDir, targetDir, s.q);
        return rotateLegByQuat(s.q, leg, s);
    }

    /** {@code RotateLegByQuat}: every bone of the leg turned and swung about the hip. */
    private static boolean rotateLegByQuat(Quaternionf delta, Leg leg, Bound s) {
        if (Math.abs(delta.w) >= 1f - 1e-7f) {
            return false; // identity
        }
        Vector3f hip = s.c.set(leg.pos[leg.numBones - 1]);
        for (int i = 0; i < leg.numBones; i++) {
            delta.mul(leg.rot[i], leg.rot[i]);
            Vector3f offset = s.d.set(leg.pos[i]).sub(hip);
            delta.transform(offset);
            leg.pos[i].set(hip).add(offset);
        }
        return true;
    }

    /** {@code DoLegReachIK}: the chain solver, and the leg's bones re-oriented and moved onto its links. */
    private boolean doLegReachIK(Leg leg, Bound s) {
        LegIKSettings settings = settings(s);
        boolean hasTwistOffset = Math.abs(leg.twistOffsetDegrees) > IkMath.KINDA_SMALL;
        boolean usingSoftIK = settings.softPercentLength < 1f && settings.softAlpha > 0f;
        boolean footAtGoal = IkMath.nearlyEqual(leg.pos[0], leg.ikFootPos, settings.reachPrecision);
        boolean usingRotationLimit = leg.definition.enableRotationLimit;
        boolean needsSolver = !footAtGoal || usingRotationLimit || usingSoftIK;
        if (!needsSolver && !hasTwistOffset) {
            return false;
        }
        // the hinge axis is the hip's own axis, in component space
        Vector3f hinge = leg.definition.hingeRotationAxis.of(leg.rot[leg.numBones - 1], s.hinge);
        for (int i = 0; i < leg.numBones; i++) {
            s.positions[i].set(leg.pos[i]);
        }
        IKChain chain = leg.ikChain;
        chain.initialize(s.positions, leg.numBones, hinge, usingRotationLimit, leg.definition.minRotationAngle);
        if (needsSolver) {
            chain.reachTarget(
                    leg.ikFootPos,
                    settings.reachPrecision,
                    settings.maxIterations,
                    settings.softPercentLength,
                    settings.softAlpha);
        }
        if (hasTwistOffset) {
            chain.applyTwistOffset(leg.twistOffsetDegrees);
        }
        // rotations: each parent turned from where its child was to where the chain put it
        for (int link = leg.numBones - 2; link >= 0; link--) {
            Vector3f initialDir = s.a.set(leg.pos[link]).sub(leg.pos[link + 1]);
            Vector3f targetDir = s.b.set(chain.location(link)).sub(chain.location(link + 1));
            IkMath.safeNormalize(initialDir);
            IkMath.safeNormalize(targetDir);
            IkMath.findBetweenNormals(initialDir, targetDir, s.q);
            s.q.mul(leg.rot[link + 1], leg.rot[link + 1]);
        }
        // translations
        for (int link = leg.numBones - 2; link >= 0; link--) {
            leg.pos[link].set(chain.location(link));
        }
        return true;
    }

    /** {@code AdjustKneeTwist}: the leg turned about hip→foot so the FK foot faces where the IK foot does. */
    private static boolean adjustKneeTwist(Leg leg, Bound s) {
        Vector3f hip = leg.pos[leg.numBones - 1];
        Vector3f footAxisZ = s.c.set(leg.ikFootPos).sub(hip);
        IkMath.safeNormalize(footAxisZ);
        Vector3f fkForward = leg.definition.footBoneForwardAxis.of(leg.rot[0], s.a);
        Vector3f ikForward = leg.definition.footBoneForwardAxis.of(leg.ikFootRot, s.b);
        // both forwards made perpendicular to hip→foot: (Z × X) × Z
        perpendicular(footAxisZ, fkForward, s.d);
        perpendicular(footAxisZ, ikForward, s.d);
        // ⚠️ Not normalised, because Unreal does not normalise them either
        // (AnimNode_LegIK.cpp:818-822 hands the double cross product straight on). A double cross
        // product of unit vectors is as long as the sine of the angle between them, and
        // FindBetweenNormals, which assumes unit input, turns by less than the full angle when it is
        // shorter — so Unreal's knee twist correction is gentler than the geometry asks for.
        // Normalising first would correct that and make this leg turn further than the same leg
        // turns in Unreal, which is not a difference worth having in the one correction that already
        // put this character's knees on backwards (doc 36 §9.6).
        return rotateLegByDeltaNormals(fkForward, ikForward, leg, s);
    }

    /** {@code inOut = (axis × inOut) × axis}. */
    private static void perpendicular(Vector3f axis, Vector3f inOut, Vector3f scratch) {
        axis.cross(inOut, scratch);
        scratch.cross(axis, inOut);
    }

    private static void decompose(Matrix4f m, Vector3f t, Quaternionf q, Vector3f scale) {
        m.getTranslation(t);
        m.getUnnormalizedRotation(q).normalize();
        if (scale != null) {
            m.getScale(scale);
        }
    }

    /** The legs as they are this instance, for the gizmo and for tests. */
    public Bound bound(AnimGraphInstance instance) {
        return state(instance);
    }

    public LegIKSettings settings() {
        return settings;
    }

    public List<LegIKDefinition> legs() {
        return legs;
    }
}

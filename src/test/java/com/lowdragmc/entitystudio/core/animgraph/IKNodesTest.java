package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.AngularRangeLimit;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneAxis;
import com.lowdragmc.entitystudio.core.animgraph.control.LegIKDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.SplineControlPoint;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ApplyLimitsNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LegIKNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.TwoBoneIKNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.ik.IkMath;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Modify Bone, Two Bone IK and Leg IK as nodes, through the compiler, on two rigs: one with an
 * ankle joint (Unreal's shape) and one whose leg ends at the knee with a marker at the shin's tail
 * (hf_man's shape, doc 36 §7 Q3). Every test reads the pose the graph produced.
 */
class IKNodesTest {

    private static final float EPS = 1e-3f;

    // ------------------------------------------------------------------ Modify Bone

    @Test
    void modifyBoneReplacesATranslationInComponentSpaceAndTheChildFollows() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(rig);
        g.modifyBone("shin", Map.of("translationMode", "Replace", "pin.translation", new float[] {0.1f, 0.4f, 0f}));
        ModelPose pose = g.pose();
        assertVector(0.1f, 0.4f, 0f, rig.position(pose, "shin"), "the shin is where the pin said");
        assertVector(0.1f, -0.1f, 0f, rig.position(pose, "foot"), "the foot hangs 0.5 below it");
    }

    @Test
    void modifyBoneAppliesScaleThenRotationThenTranslation() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(rig);
        g.modifyBone(
                "shin",
                Map.of(
                        "translationMode",
                        "Replace",
                        "rotationMode",
                        "Replace",
                        "scaleMode",
                        "Replace",
                        "pin.scale",
                        new float[] {2f, 2f, 2f},
                        "pin.rotation",
                        new float[] {0f, 0f, 90f},
                        "pin.translation",
                        new float[] {1f, 0.5f, 0f}));
        ModelPose pose = g.pose();
        assertVector(1f, 0.5f, 0f, rig.position(pose, "shin"));
        // the foot's local (0,−0.5,0): scaled to (0,−1,0), turned 90° about Z to (1,0,0), then carried
        assertVector(2f, 0.5f, 0f, rig.position(pose, "foot"), "scale, then rotation, then translation");
    }

    @Test
    void modifyBoneAddsInBoneSpaceAlongTheBonesOwnAxes() {
        Rig rig = Rig.ankle();
        // the thigh is turned 90° about Z by the animation, so its bone-space +X is the rig's +Y
        Graph g = new Graph(rig, rig.clip(track("thigh", TrackPath.ROTATION, 0f, 0f, 0.70710677f, 0.70710677f)));
        g.modifyBone(
                "thigh",
                Map.of("translationMode", "Additive", "translationSpace", "BoneSpace", "pin.translation", new float[] {
                    0.2f, 0f, 0f
                }));
        ModelPose pose = g.pose();
        assertVector(0f, 1.2f, 0f, rig.position(pose, "thigh"), "+X in the bone's frame is +Y in the rig's");
    }

    /**
     * An additive rotation goes on the LEFT of the bone's own — {@code BoneQuat * Rotation}, the
     * pin's turn applied after — which is only visible when the two do not commute: a bone already
     * turned about Z, given a turn about X.
     */
    @Test
    void modifyBoneAddsARotationAfterTheBonesOwn() {
        Rig rig = Rig.ankle();
        // the shin turned 90° about Z by the animation; the node adds 90° about X in component space
        Graph g = new Graph(rig, rig.clip(track("shin", TrackPath.ROTATION, 0f, 0f, 0.70710677f, 0.70710677f)));
        g.modifyBone("shin", Map.of("rotationMode", "Additive", "pin.rotation", new float[] {90f, 0f, 0f}));
        ModelPose pose = g.pose();
        // the foot hangs at the shin's local (0,−0.5,0): Rz(90°) takes it to (0.5,0,0), then Rx(90°)
        // leaves +X alone — the foot is beside the shin. The other order would put it at (0,0,−0.5)
        Vector3f shin = rig.position(pose, "shin");
        assertVector(shin.x + 0.5f, shin.y, shin.z, rig.position(pose, "foot"));
    }

    /**
     * "Bone space" is the animation's frame of the bone, not the frame the node's own
     * rotation just made — Unreal's {@code ConvertCSTransformToBoneSpace} reads the pose, and the
     * pose is not written until the node is done. So an additive translation in bone space after a
     * rotation still moves along the axes the animation had: that is what Unreal's "we apply scale
     * first, and rotation, and translation" amounts to, and why its comment says to translate
     * first you need two nodes. (Which also makes the order of the three blocks in the code
     * unobservable — the three channels are independent components of one relative transform.)
     */
    @Test
    void modifyBoneAddsATranslationAlongTheAnimatedBonesAxes() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(rig);
        g.modifyBone(
                "shin",
                Map.of(
                        "rotationMode",
                        "Replace",
                        "pin.rotation",
                        new float[] {0f, 0f, 90f},
                        "translationMode",
                        "Additive",
                        "translationSpace",
                        "BoneSpace",
                        "pin.translation",
                        new float[] {0.2f, 0f, 0f}));
        // the animated shin's +X is the rig's +X, whatever the node turned it to: sideways, not up
        assertVector(0.2f, 0.5f, 0f, rig.position(g.pose(), "shin"));
    }

    @Test
    void aVectorPinTakesAMakeVector() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(rig);
        IRNode modify = g.modifyBone("shin", Map.of("translationMode", "Replace"));
        IRNode make = g.g.add(NodeTypeIds.EXPR_MAKE_VECTOR, opts("pin.x", 0.25f, "pin.y", 0.5f, "pin.z", 0f));
        g.g.wire(make, "out", modify, "translation");
        assertVector(0.25f, 0.5f, 0f, rig.position(g.pose(), "shin"));
    }

    @Test
    void aNumberWiredIntoAVectorPinIsACompileError() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(rig);
        IRNode modify = g.modifyBone("shin", Map.of("translationMode", "Replace"));
        IRNode number = g.g.add(NodeTypeIds.EXPR_ADD, opts("pin.a", 1f, "pin.b", 2f));
        g.g.wire(number, "out", modify, "translation");
        CompileResult result = AnimGraphCompiler.compile(g.build());
        assertFalse(result.success(), "a number into a vector pin does not compile");
        assertTrue(
                result.report().messages().toString().contains("takes a vector"),
                "and says so: " + result.report().messages());
    }

    @Test
    void aModifyBoneAtHalfAlphaMovesHalfWayInLocalSpace() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(rig);
        g.modifyBone(
                "shin",
                Map.of(
                        "translationMode",
                        "Replace",
                        "pin.translation",
                        new float[] {0.1f, 0.4f, 0f},
                        "pin.alpha",
                        0.5f));
        // the shin's local goes from (0,−0.5,0) to (0.1,−0.6,0); half way is (0.05,−0.55,0) under a thigh at (0,1,0)
        assertVector(0.05f, 0.45f, 0f, rig.position(g.pose(), "shin"));
    }

    // ------------------------------------------------------------------ Two Bone IK

    @Test
    void twoBoneIKReachesTheGoalOnARigWithAnAnkle() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(rig);
        g.twoBoneIK(
                "foot",
                "",
                Map.of("pin.effectorLocation", new float[] {0.3f, 0.2f, 0f}, "pin.jointTargetLocation", new float[] {
                    0f, 0.5f, 1f
                }));
        ModelPose pose = g.pose();
        Vector3f foot = rig.position(pose, "foot");
        Vector3f knee = rig.position(pose, "shin");
        Vector3f hip = rig.position(pose, "thigh");
        assertVector(0.3f, 0.2f, 0f, foot, "the foot is on the goal");
        assertEquals(0.5f, knee.distance(hip), EPS, "the thigh kept its length");
        assertEquals(0.5f, foot.distance(knee), EPS, "and the shin");
        assertTrue(knee.z > 0.1f, "the knee bent towards the joint target: " + knee);
        // the end bone keeps its rotation, so the toe still points the way it did
        assertVector(foot.x, foot.y, foot.z + 0.2f, rig.position(pose, "toe"), "the toe rides on an unturned foot");
    }

    /** hf_man's shape: no ankle joint, a marker where the shin's tail is. The tail reaches the goal. */
    @Test
    void twoBoneIKReachesWithTheShinsTailOnATwoJointRig() {
        Rig rig = Rig.marker();
        Graph g = new Graph(rig);
        g.twoBoneIK(
                "ik",
                "shin",
                Map.of("pin.effectorLocation", new float[] {0.3f, 0.2f, 0f}, "pin.jointTargetLocation", new float[] {
                    0f, 0.5f, 1f
                }));
        ModelPose pose = g.pose();
        Vector3f knee = rig.position(pose, "shin");
        Vector3f hip = rig.position(pose, "thigh");
        // the tail is 0.5 down the shin's own −Y
        Vector3f tail = pose.matrix(rig.skeleton.indexOf("shin")).transformPosition(new Vector3f(0f, -0.5f, 0f));
        assertVector(0.3f, 0.2f, 0f, tail, "the shin's tail is on the goal");
        assertEquals(0.5f, knee.distance(hip), EPS);
        assertTrue(knee.z > 0.1f, "the knee bent: " + knee);
        assertVector(0f, 0f, 0f, rig.position(pose, "ik"), "the marker itself is not written");
        TwoBoneIKNode node = g.instance.nodesOf(TwoBoneIKNode.class).getFirst();
        assertTrue(node.solved(g.instance).chain().footIsVirtual);
    }

    @Test
    void twoBoneIKReadsAnEffectorInBoneSpaceOffItsTargetBone() {
        Rig rig = Rig.ankle();
        // the IK foot bone is animated to (0.3, 0.3, 0): a goal the graph carries in the pose
        Graph g = new Graph(rig, rig.clip(track("ik_foot", TrackPath.TRANSLATION, 0.3f, -0.7f, 0f)));
        g.twoBoneIK(
                "foot",
                "",
                Map.of(
                        "effectorLocationSpace",
                        "BoneSpace",
                        "effectorTarget",
                        "ik_foot",
                        "pin.jointTargetLocation",
                        new float[] {0f, 0.5f, 1f}));
        assertVector(0.3f, 0.3f, 0f, rig.position(g.pose(), "foot"), "the foot went to the IK bone");
    }

    @Test
    void twoBoneIKWithoutTwistKeepsTheAnimatedTwistOfTheLimb() {
        Rig rig = Rig.ankle();
        // the thigh twisted 45° about its own −Y axis by the animation
        Graph g = new Graph(rig, rig.clip(track("thigh", TrackPath.ROTATION, 0f, 0.38268343f, 0f, 0.92387953f)));
        g.twoBoneIK(
                "foot",
                "",
                Map.of(
                        "allowTwist",
                        false,
                        "twistAxis",
                        new float[] {0f, 1f, 0f},
                        "pin.effectorLocation",
                        new float[] {0.3f, 0.2f, 0f},
                        "pin.jointTargetLocation",
                        new float[] {0f, 0.5f, 1f}));
        ModelPose pose = g.pose();
        assertVector(0.3f, 0.2f, 0f, rig.position(pose, "foot"), "still reaches");
        Quaternionf thigh = pose.matrix(rig.skeleton.indexOf("thigh"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        Quaternionf swing = new Quaternionf();
        Quaternionf twist = new Quaternionf();
        IkMath.toSwingTwist(thigh, new Vector3f(0f, 1f, 0f), swing, twist);
        assertEquals(45f, Math.toDegrees(twist.angle()), 0.5f, "the animation's twist about the bone survives");
    }

    /**
     * {@code bMaintainEffectorRelRot} replaces the end bone's whole transform with
     * {@code EndBoneLocalTransform * LowerLimbCSTransform} (in
     * {@code FAnimNode_TwoBoneIK::EvaluateSkeletalControl_AnyThread}), so the end hangs off the solved shin at the
     * length the animation gave it. Keeping the solved position and only taking the rotation (what this once did)
     * agrees with that exactly while the limb is not stretched, which is every other test here — stretch it and
     * Unreal's end bone stays short of the target where that one reached it.
     */
    @Test
    void theEndBoneKeepsItsOwnLengthUnderAStretchedLimb() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(rig, rig.clip());
        g.twoBoneIK(
                "foot",
                "",
                Map.of(
                        "allowStretching",
                        true,
                        "startStretchRatio",
                        0.5f,
                        "maxStretchScale",
                        2f,
                        "maintainEffectorRelRot",
                        true,
                        "pin.effectorLocation",
                        new float[] {0f, -0.2f, 0f}, // 1.2 below the hips: past a 1.0 leg
                        "pin.jointTargetLocation",
                        new float[] {0f, 0.5f, 1f}));
        ModelPose pose = g.pose();
        Vector3f knee = rig.position(pose, "shin");
        Vector3f foot = rig.position(pose, "foot");
        assertEquals(
                0.5f,
                knee.distance(foot),
                1e-3f,
                "the end bone stayed its own length below the knee: knee " + knee + " foot " + foot);
        assertTrue(foot.y > -0.2f + 1e-3f, "so it does not reach the stretched target: " + foot);
    }

    /**
     * {@code BCS_ParentBoneSpace} carries a rotation, and it is the parent bone's: Unreal composes
     * the whole transform ({@code InOutBoneSpaceTM *= ParentTM}, in
     * {@code FAnimationRuntime::ConvertBoneSpaceTransformToCS}) from an identity, so what comes out is
     * {@code ParentTM}'s own rotation. Left at the identity, as it once was, {@code TakeRotationFromEffectorSpace}
     * pinned the end bone to the rig's axes, which looks right only while the parent happens to be unrotated.
     */
    @Test
    void anEffectorInParentBoneSpaceCarriesItsParentsRotation() {
        Rig rig = Rig.ankle();
        // the hips, which the IK bone hangs from, turned 40° about z by the animation
        Graph g = new Graph(rig, rig.clip(track("hips", TrackPath.ROTATION, 0f, 0f, 0.34202014f, 0.93969262f)));
        g.twoBoneIK(
                "foot",
                "",
                Map.of(
                        "effectorLocationSpace",
                        "ParentBoneSpace",
                        "effectorTarget",
                        "ik_foot",
                        "takeRotationFromEffectorSpace",
                        true,
                        "pin.jointTargetLocation",
                        new float[] {0f, 0.5f, 1f}));
        ModelPose pose = g.pose();
        Quaternionf foot = pose.matrix(rig.skeleton.indexOf("foot"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        Quaternionf hips = pose.matrix(rig.skeleton.indexOf("hips"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        assertEquals(
                1f,
                Math.abs(foot.dot(hips)),
                1e-3f,
                "the foot turned with the bone its target hangs from: foot " + foot + " hips " + hips);
    }

    /**
     * The test above cannot see the switch at all, and neither could any other: with the twist
     * axis lying along the limb, the rotation from the old limb direction to the new one has
     * its axis perpendicular to both, so it never carries a twist about that axis, and removing one
     * is a no-op on every input. A bone that twists about an axis across the limb — the way a rig
     * laid out along X does — is where the switch has anything to remove.
     */
    @Test
    void theTwistSwitchOnlyShowsOnALimbAcrossItsTwistAxis() {
        Vector3f axis = new Vector3f(1f, 0f, 0f);
        float[] outOfPlane = {0.3f, 0.2f, 0.3f}; // out of the plane the leg hangs in, so the swing twists

        Rig rig = Rig.ankle();
        Graph allowed = new Graph(rig, rig.clip());
        allowed.twoBoneIK(
                "foot",
                "",
                Map.of(
                        "allowTwist",
                        true,
                        "twistAxis",
                        new float[] {1f, 0f, 0f},
                        "pin.effectorLocation",
                        outOfPlane,
                        "pin.jointTargetLocation",
                        new float[] {0f, 0.5f, 1f}));
        ModelPose allowedPose = allowed.pose();
        assertVector(0.3f, 0.2f, 0.3f, rig.position(allowedPose, "foot"), "it reaches either way");
        float withTwist = twistDegrees(rig, allowedPose, axis);
        assertTrue(withTwist > 5f, "the solve put a twist about the bone's own axis into the thigh: " + withTwist);

        Rig other = Rig.ankle();
        Graph removed = new Graph(other, other.clip());
        removed.twoBoneIK(
                "foot",
                "",
                Map.of(
                        "allowTwist",
                        false,
                        "twistAxis",
                        new float[] {1f, 0f, 0f},
                        "pin.effectorLocation",
                        outOfPlane,
                        "pin.jointTargetLocation",
                        new float[] {0f, 0.5f, 1f}));
        ModelPose removedPose = removed.pose();
        assertVector(0.3f, 0.2f, 0.3f, other.position(removedPose, "foot"), "and still reaches with it taken out");
        assertEquals(0f, twistDegrees(other, removedPose, axis), 0.5f, "but the thigh keeps none of it");
    }

    /** How far a bone is twisted about {@code axis}, in degrees. */
    private static float twistDegrees(Rig rig, ModelPose pose, Vector3f axis) {
        Quaternionf bone = pose.matrix(rig.skeleton.indexOf("thigh"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        Quaternionf swing = new Quaternionf();
        Quaternionf twist = new Quaternionf();
        IkMath.toSwingTwist(bone, axis, swing, twist);
        return (float) Math.toDegrees(twist.angle());
    }

    // ------------------------------------------------------------------ FABRIK

    /**
     * The whole point of the node: a chain of four bones reaches a goal Two Bone IK could
     * not be pointed at, and every bone keeps its length while doing it.
     */
    @Test
    void fabrikReachesAGoalWithAChainOfFourBones() {
        Rig rig = Rig.tail();
        Graph g = new Graph(rig);
        g.fabrik("t4", "root", Map.of("pin.effectorLocation", new float[] {1.2f, 0.6f, 0f}));
        ModelPose pose = g.pose();

        // within Precision (0.01) of the goal, which is what the node promises — not exactly on it
        assertEquals(
                0f, rig.position(pose, "t4").distance(new Vector3f(1.2f, 0.6f, 0f)), 0.02f, "the tip is on the goal");
        assertVector(0f, 1f, 0f, rig.position(pose, "root"), "and the root never moves");
        assertBoneLengths(rig, pose);
    }

    /**
     * A zero-length bone rides its parent instead of entering the chain. Its length is
     * nothing to preserve and its direction is undefined — FABRIK divides by both. This rig has a
     * helper bone sitting exactly on {@code t2}, which is what a twist or attachment bone in the
     * middle of a chain looks like, and the solve has to come out finite and still reach.
     */
    @Test
    void fabrikCarriesAZeroLengthBoneWithItsParent() {
        Rig rig = Rig.tail();
        Graph g = new Graph(rig);
        g.fabrik("t4", "root", Map.of("pin.effectorLocation", new float[] {0.8f, 1.2f, 0.3f}));
        ModelPose pose = g.pose();

        Vector3f t2 = rig.position(pose, "t2");
        Vector3f helper = rig.position(pose, "helper");
        assertVector(t2.x, t2.y, t2.z, helper, "the helper stays on the bone it sits on");
        assertTrue(Float.isFinite(helper.x) && Float.isFinite(helper.y) && Float.isFinite(helper.z));
        assertBoneLengths(rig, pose);
        // and t2 itself must have TURNED. Letting the zero-length bone into the chain leaves the
        // link pair t2→helper with no direction between them, the rotation rebuild skips it, and t2
        // keeps the animation's rotation while its position moves — a bone in the right place whose
        // mesh faces the wrong way. Positions alone cannot see that.
        Quaternionf turned = pose.matrix(rig.skeleton.indexOf("t2"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        assertTrue(Math.abs(turned.w) < 0.99f, "t2 turned with the chain, w = " + turned.w);
    }

    /**
     * Out of reach, the chain straightens toward the goal rather than stretching to it — which is
     * the difference between an arm pointing at something far away and an arm made of rubber.
     */
    @Test
    void fabrikOutOfReachPointsAtTheGoalWithoutStretching() {
        Rig rig = Rig.tail();
        Graph g = new Graph(rig);
        g.fabrik("t4", "root", Map.of("pin.effectorLocation", new float[] {0f, 9f, 0f}));
        ModelPose pose = g.pose();

        Vector3f tip = rig.position(pose, "t4");
        assertVector(0f, 3f, 0f, tip, "straight up from the root, two blocks of chain long");
        assertBoneLengths(rig, pose);
    }

    /** {@code CopyFromTarget}: the tip takes the effector's own rotation, not the chain's. */
    @Test
    void fabrikTipCanTakeTheEffectorsRotation() {
        Rig rig = Rig.tail();
        // the effector read in the ik-style bone space of t1, whose rotation the tip then copies
        // The effector is read in the SPACE OF A TURNED BONE, so the rotation it carries is not
        // the identity. Read in component space it would be — and then "took the effector's
        // rotation" and "left the incoming rotation alone" produce the same answer, which is a test
        // that cannot tell CopyFromTarget from KeepComponentSpaceRotation.
        // t3 cancels t1, so the TIP comes in at the identity while the effector bone t1 is at 90°.
        // Without the cancellation the tip inherits t1's rotation and "took the target's" and "kept
        // its own" are the same answer — which is how the first version of this test passed with
        // CopyFromTarget doing nothing at all.
        Graph turned = new Graph(
                rig,
                rig.clip(
                        track("t1", TrackPath.ROTATION, 0f, 0f, 0.70710677f, 0.70710677f),
                        track("t3", TrackPath.ROTATION, 0f, 0f, -0.70710677f, 0.70710677f)));
        turned.fabrik(
                "t4",
                "root",
                Map.of(
                        "pin.effectorLocation",
                        new float[] {0.5f, 0.5f, 0f},
                        "effectorRotationSource",
                        "CopyFromTarget",
                        "effectorTransformSpace",
                        "BoneSpace",
                        "effectorTarget",
                        "t1"));
        ModelPose pose = turned.pose();

        // compared against the effector bone as the ANIMATION had it, not as the pose ends up:
        // t1 is on the chain, so the solve turns it too, and the node read the effector's space
        // before doing so
        Graph before = new Graph(
                rig,
                rig.clip(
                        track("t1", TrackPath.ROTATION, 0f, 0f, 0.70710677f, 0.70710677f),
                        track("t3", TrackPath.ROTATION, 0f, 0f, -0.70710677f, 0.70710677f)));
        Quaternionf target = before.pose()
                .matrix(rig.skeleton.indexOf("t1"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();

        Quaternionf tip = pose.matrix(rig.skeleton.indexOf("t4"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        assertEquals(
                1f, Math.abs(tip.dot(target)), 1e-2f, "the tip took the effector bone's rotation, not the chain's");
    }

    /** A tip that is not below the root leaves the pose alone — Unreal refuses the same case. */
    @Test
    void fabrikWithATipOutsideTheRootsBranchDoesNothing() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(rig);
        g.fabrik("ik_foot", "thigh", Map.of("pin.effectorLocation", new float[] {2f, 2f, 0f}));
        ModelPose pose = g.pose();
        assertVector(0f, 0f, 0f, rig.position(pose, "ik_foot"), "the ik bone is where the bind pose has it");
    }

    /** Every bone of the tail keeps the length the bind pose gave it. */
    private static void assertBoneLengths(Rig rig, ModelPose pose) {
        String[] chain = {"root", "t1", "t2", "t3", "t4"};
        float[] expected = {0.5f, 0.5f, 0.5f, 0.5f};
        for (int i = 0; i < expected.length; i++) {
            float length = rig.position(pose, chain[i + 1]).distance(rig.position(pose, chain[i]));
            assertEquals(expected[i], length, 0.01f, chain[i] + "→" + chain[i + 1] + " changed length");
        }
    }

    // ------------------------------------------------------------------ CCDIK

    /** The tip reaches, on the same four-bone tail FABRIK was given, and no bone stretches. */
    @Test
    void ccdIkReachesAGoalWithAChainOfFourBones() {
        Rig rig = Rig.tail();
        Graph g = new Graph(rig);
        g.ccdIk("t4", "root", Map.of("pin.effectorLocation", new float[] {1.2f, 0.6f, 0f}, "maxIterations", 60));
        ModelPose pose = g.pose();

        assertEquals(
                0f, rig.position(pose, "t4").distance(new Vector3f(1.2f, 0.6f, 0f)), 0.05f, "the tip is on the goal");
        assertVector(0f, 1f, 0f, rig.position(pose, "root"), "and the root never moves");
        assertBoneLengths(rig, pose);
    }

    /**
     * The per-joint limit is live with {@code enableRotationLimit} off. Zero degrees per
     * joint leaves the pose exactly as the animation had it — through the node, options and all,
     * which is the level the setting is actually read at.
     */
    @Test
    void ccdIkWithZeroPerJointLimitLeavesThePoseAlone() {
        Rig rig = Rig.tail();
        Graph g = new Graph(rig);
        g.ccdIk(
                "t4",
                "root",
                Map.of(
                        "pin.effectorLocation",
                        new float[] {1.2f, 0.6f, 0f},
                        "maxIterations",
                        60,
                        "rotationLimits",
                        "0,0,0,0,0,0"));
        ModelPose pose = g.pose();

        assertVector(0f, -1f, 0f, rig.position(pose, "t4"), "the tail still hangs where it was");
    }

    /** A zero-length bone in the chain rides its parent, whole transform and all. */
    @Test
    void ccdIkCarriesAZeroLengthBoneWithItsParent() {
        Rig rig = Rig.tail();
        Graph g = new Graph(rig);
        g.ccdIk("t4", "root", Map.of("pin.effectorLocation", new float[] {0.8f, 1.2f, 0.3f}, "maxIterations", 40));
        ModelPose pose = g.pose();

        Vector3f t2 = rig.position(pose, "t2");
        assertVector(t2.x, t2.y, t2.z, rig.position(pose, "helper"), "the helper stays on the bone it sits on");
        assertBoneLengths(rig, pose);
        // The assertions above are both unfalsifiable on their own: the helper's bind
        // translation is zero so its position is t2's under ANY implementation (the base class
        // carries descendants), and turning joints cannot change bone lengths. What has teeth is
        // the ROTATION — Unreal assigns a zero-length child its parent link's whole transform, and
        // t2 itself has to have turned for the solve to have done anything.
        Quaternionf t2Turn = pose.matrix(rig.skeleton.indexOf("t2"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        Quaternionf helperTurn = pose.matrix(rig.skeleton.indexOf("helper"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        assertTrue(Math.abs(t2Turn.w) < 0.99f, "t2 turned with the chain, w = " + t2Turn.w);
        assertEquals(
                0f, Math.abs(t2Turn.dot(helperTurn)) - 1f, 1e-3f, "the helper took its parent link's rotation too");
    }

    /** A tip outside the root's branch is refused, as in FABRIK and in Unreal. */
    @Test
    void ccdIkWithATipOutsideTheRootsBranchDoesNothing() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(rig);
        g.ccdIk("ik_foot", "thigh", Map.of("pin.effectorLocation", new float[] {2f, 2f, 0f}));
        assertVector(0f, 0f, 0f, rig.position(g.pose(), "ik_foot"));
    }

    // ------------------------------------------------------------------ Apply Limits

    private static AngularRangeLimit limitOf(String bone, float minZ, float maxZ) {
        AngularRangeLimit limit = new AngularRangeLimit();
        limit.bone = BoneName.of(bone);
        limit.limitMin.set(-180f, -180f, minZ);
        limit.limitMax.set(180f, 180f, maxZ);
        return limit;
    }

    /** A bone turned past its range is pulled back to the edge of it. */
    @Test
    void applyLimitsClampsABoneToItsRange() {
        Rig rig = Rig.ankle();
        // the animation turns the shin 90° about Z; the limit allows 30
        Graph g = new Graph(rig, rig.clip(track("shin", TrackPath.ROTATION, 0f, 0f, 0.70710677f, 0.70710677f)));
        g.applyLimits(Map.of(), limitOf("shin", -30f, 30f));
        ModelPose pose = g.pose();

        Quaternionf shin = pose.matrix(rig.skeleton.indexOf("shin"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        float degrees = (float) Math.toDegrees(2.0 * Math.acos(Math.min(1.0, Math.abs(shin.w))));
        assertEquals(30f, degrees, 1f, "the shin was pulled back to the edge of its range");
    }

    /** A bone inside its range is not touched at all. */
    @Test
    void applyLimitsLeavesABoneInsideItsRangeAlone() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(rig, rig.clip(track("shin", TrackPath.ROTATION, 0f, 0f, 0.70710677f, 0.70710677f)));
        g.applyLimits(Map.of(), limitOf("shin", -120f, 120f));
        ModelPose pose = g.pose();

        Quaternionf shin = pose.matrix(rig.skeleton.indexOf("shin"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        float degrees = (float) Math.toDegrees(2.0 * Math.acos(Math.min(1.0, Math.abs(shin.w))));
        assertEquals(90f, degrees, 1f, "the animation's ninety degrees are still there");
    }

    /**
     * The children come along. Clamping a joint moves everything below it, and the base
     * class's re-walk is what makes that true — a limit that pulled a bone back and left its foot
     * where the animation had it would tear the leg apart.
     */
    @Test
    void applyLimitsCarriesTheBonesBelowTheClampedOne() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(rig, rig.clip(track("shin", TrackPath.ROTATION, 0f, 0f, 0.70710677f, 0.70710677f)));
        g.applyLimits(Map.of(), limitOf("shin", 0f, 0f)); // pinned to the bind pose
        ModelPose pose = g.pose();

        // with the shin back at its bind rotation the foot hangs straight below it again
        Vector3f shin = rig.position(pose, "shin");
        assertVector(shin.x, shin.y - 0.5f, shin.z, rig.position(pose, "foot"), "the foot followed the shin back");
    }

    /** Two limited bones on one chain: the second one still clamps. */
    @Test
    void applyLimitsClampsTwoBonesOnTheSameChain() {
        Rig rig = Rig.tail();
        Graph g = new Graph(
                rig,
                rig.clip(
                        track("t1", TrackPath.ROTATION, 0f, 0f, 0.70710677f, 0.70710677f),
                        track("t2", TrackPath.ROTATION, 0f, 0f, 0.70710677f, 0.70710677f)));
        g.applyLimits(Map.of(), limitOf("t1", -30f, 30f), limitOf("t2", -30f, 30f));
        ModelPose pose = g.pose();

        Quaternionf t1World = pose.matrix(rig.skeleton.indexOf("t1"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        Quaternionf t2World = pose.matrix(rig.skeleton.indexOf("t2"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        // t2's LOCAL rotation is what the limit acts on: t1World^-1 * t2World
        Quaternionf t2Local = new Quaternionf(t1World).invert().mul(t2World).normalize();
        float t2LocalDegrees = (float) Math.toDegrees(2.0 * Math.acos(Math.min(1.0, Math.abs(t2Local.w))));
        assertEquals(30f, t2LocalDegrees, 1f, "the second limited bone was clamped too");
    }

    /** A name the rig does not have is skipped, and the rows beside it still apply. */
    @Test
    void applyLimitsSkipsAMissingBoneAndKeepsGoing() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(rig, rig.clip(track("shin", TrackPath.ROTATION, 0f, 0f, 0.70710677f, 0.70710677f)));
        IRNode node = g.applyLimits(Map.of(), limitOf("no_such_bone", 0f, 0f), limitOf("shin", -30f, 30f));
        ModelPose pose = g.pose();

        Quaternionf shin = pose.matrix(rig.skeleton.indexOf("shin"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        float degrees = (float) Math.toDegrees(2.0 * Math.acos(Math.min(1.0, Math.abs(shin.w))));
        assertEquals(30f, degrees, 1f, "the second row still ran");
        // and EXACTLY one row fired — the missing bone was skipped, not silently counted
        assertEquals(1, g.applyLimitsBound(node).clampedCount(), "one row clamped, one was skipped");
    }

    /**
     * The offset moves the whole range, so a limit can sit somewhere other than the bind pose.
     *
     * <p>A range of exactly zero pins the bone to its bind rotation; the same range offset by 30°
     * pins it 30° away instead. Unreal drives this from a pin per frame and we do not (doc 36
     * §4) — the value is authored, but it is the same arithmetic.
     */
    @Test
    void applyLimitsMovesTheWholeRangeByTheOffset() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(rig, rig.clip(track("shin", TrackPath.ROTATION, 0f, 0f, 0.70710677f, 0.70710677f)));
        AngularRangeLimit pinned = limitOf("shin", 0f, 0f);
        pinned.offset.set(0f, 0f, 30f);
        g.applyLimits(Map.of(), pinned);
        ModelPose pose = g.pose();

        Quaternionf shin = pose.matrix(rig.skeleton.indexOf("shin"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        float degrees = (float) Math.toDegrees(2.0 * Math.acos(Math.min(1.0, Math.abs(shin.w))));
        assertEquals(30f, degrees, 1f, "the range of zero was moved to thirty degrees");
    }

    /** Half an alpha pulls the bone half way back, like every other skeletal control. */
    @Test
    void applyLimitsAtHalfAlphaClampsHalfWay() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(rig, rig.clip(track("shin", TrackPath.ROTATION, 0f, 0f, 0.70710677f, 0.70710677f)));
        g.applyLimits(Map.of("pin.alpha", 0.5f), limitOf("shin", -30f, 30f));
        ModelPose pose = g.pose();

        Quaternionf shin = pose.matrix(rig.skeleton.indexOf("shin"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        float degrees = (float) Math.toDegrees(2.0 * Math.acos(Math.min(1.0, Math.abs(shin.w))));
        assertEquals(60f, degrees, 2f, "half way between the animation's 90 and the limit's 30");
    }

    // ------------------------------------------------------------------ Spline IK

    private static SplineControlPoint handleAt(float x, float y, float z) {
        SplineControlPoint point = new SplineControlPoint();
        point.translation.set(x, y, z);
        return point;
    }

    /**
     * Every handle at zero changes nothing. The curve starts as the chain's own bind pose,
     * so a freshly added node is safe to drop into a working graph — and a node that moved the
     * chain on the frame it was added would be unusable for exactly that reason.
     */
    @Test
    void splineIkWithUntouchedHandlesLeavesTheChainWhereItWas() {
        Rig rig = Rig.tail();
        Graph g = new Graph(rig);
        g.splineIk(
                "root",
                "t4",
                Map.of("boneAxis", "Y"),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f));
        ModelPose pose = g.pose();

        assertVector(0f, 1f, 0f, rig.position(pose, "root"));
        assertVector(0f, -1f, 0f, rig.position(pose, "t4"), "the tail still hangs straight down");
        assertBoneLengths(rig, pose);
    }

    /** A handle moved sideways bends the chain through it, and the bones keep their lengths. */
    @Test
    void splineIkBendsTheChainThroughAMovedHandle() {
        Rig rig = Rig.tail();
        Graph g = new Graph(rig);
        g.splineIk(
                "root",
                "t4",
                Map.of("boneAxis", "Y"),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f),
                handleAt(0.6f, 0f, 0f),
                handleAt(0.6f, 0f, 0f),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f));
        ModelPose pose = g.pose();

        assertVector(0f, 1f, 0f, rig.position(pose, "root"), "the first bone stays put");
        assertTrue(
                rig.position(pose, "t2").x > 0.1f,
                "the middle of the chain followed the handle, got " + rig.position(pose, "t2"));
        assertBoneLengths(rig, pose);
    }

    /**
     * Stretch 0 keeps the bone lengths, so a chain shorter than its curve stops early.
     * This is the setting most likely to be misread as a bug: bending a curve makes it longer, and
     * without stretch the last bone no longer reaches the end of it.
     */
    @Test
    void splineIkWithoutStretchKeepsBoneLengthsOnALongerCurve() {
        Rig rig = Rig.tail();
        Graph g = new Graph(rig);
        g.splineIk(
                "root",
                "t4",
                Map.of("boneAxis", "Y", "stretch", 0f),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f),
                handleAt(1.2f, 0f, 0f),
                handleAt(1.2f, 0f, 0f),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f));
        ModelPose pose = g.pose();
        // The liveness gate. 0.5 is the BIND spacing, so an assertion on the lengths alone
        // passes on a node that did not run at all — a missing bone, a false isValidToEvaluate, a
        // gated alpha all look identical to a perfectly preserved chain.
        assertTrue(
                rig.position(pose, "t2").x > 0.1f,
                "the node actually moved the chain, got " + rig.position(pose, "t2"));
        assertBoneLengths(rig, pose);
    }

    /** And stretch 1 lets them grow so the chain covers the whole curve. */
    @Test
    void splineIkWithStretchLetsTheBonesGrow() {
        Rig rig = Rig.tail();
        Graph tight = new Graph(rig);
        tight.splineIk(
                "root",
                "t4",
                Map.of("boneAxis", "Y", "stretch", 0f),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f),
                handleAt(1.2f, 0f, 0f),
                handleAt(1.2f, 0f, 0f),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f));
        Graph stretched = new Graph(rig);
        stretched.splineIk(
                "root",
                "t4",
                Map.of("boneAxis", "Y", "stretch", 1f),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f),
                handleAt(1.2f, 0f, 0f),
                handleAt(1.2f, 0f, 0f),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f));

        // Measured as "how far down the curve the chain got", NOT as "the last bone is longer".
        // Each step walks a STRAIGHT LINE of the bone's length from the previous bone and takes
        // where that crosses the curve — a chord, not an arc — so on a curve that bends hard the
        // chain covers less curve than its own length, and a stretched chain piles its last bones
        // up on the end rather than spacing them evenly. That is Unreal's algorithm, not a fault,
        // and an assertion about the last bone's length reads it as one.
        Vector3f curveEnd = new Vector3f(0f, -1f, 0f); // where the bind pose leaves the tip
        float tightGap = rig.position(tight.pose(), "t4").distance(curveEnd);
        float stretchedGap = rig.position(stretched.pose(), "t4").distance(curveEnd);
        assertTrue(
                stretchedGap < tightGap - 0.1f,
                "the stretched chain reaches further down the curve: " + stretchedGap + " left against " + tightGap);
    }

    /**
     * At full alpha the node REPLACES the animation on its chain.
     *
     * <p>The curve is built from the bind pose, not from the incoming pose, so a chain the
     * animation has bent is pulled back onto the rig's own shape. That is the node's contract and
     * the thing an author has to know before putting one downstream of a walk cycle — and it is
     * invisible in every test whose animation happens to match the bind pose.
     */
    @Test
    void splineIkOverridesWhateverTheAnimationDidToTheChain() {
        Rig rig = Rig.tail();
        // the animation swings t2 ninety degrees about Z, which throws the rest of the tail sideways
        Graph animated = new Graph(rig, rig.clip(track("t2", TrackPath.ROTATION, 0f, 0f, 0.70710677f, 0.70710677f)));
        Vector3f bentTip = rig.position(animated.pose(), "t4");
        assertTrue(Math.abs(bentTip.x) > 0.5f, "the animation really did bend it, got " + bentTip);

        Graph g = new Graph(rig, rig.clip(track("t2", TrackPath.ROTATION, 0f, 0f, 0.70710677f, 0.70710677f)));
        g.splineIk(
                "root",
                "t4",
                Map.of("boneAxis", "Y"),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f),
                handleAt(0f, 0f, 0f));

        assertVector(
                0f,
                -1f,
                0f,
                rig.position(g.pose(), "t4"),
                "the curve is the bind pose's, so the tail is pulled back onto it");
    }

    /**
     * Fewer handles than bones — {@code autoCalculateSpline} off, the path where the curve is
     * approximated by {@code pointCount} points sampled along a curve through the bones.
     *
     * <p>The path where a control point's index is NOT a bone's index, and the one that catches
     * a node reading one array with the other's index. The rig's bones have distinct bind
     * rotations, so a point that took bone {@code i}'s rotation instead of its own sampled one
     * comes out visibly wrong at the tip.
     */
    @Test
    void splineIkWithFewerHandlesThanBonesStillLaysTheChainOnTheCurve() {
        // the twisted rig, not the plain one: every bone here has its OWN bind rotation, which
        // is what makes "point 2's sampled key" and "bone 2's bind rotation" two different values
        Rig rig = Rig.twistedTail();
        // the rig's own bind rotation for the LAST bone, read with no node in the graph at all
        Quaternionf bindTip = new Graph(rig)
                .pose()
                .matrix(rig.skeleton.indexOf("t5"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();

        Graph g = new Graph(rig);
        g.splineIk(
                "root",
                "t5",
                Map.of("boneAxis", "Y", "autoCalculateSpline", false, "pointCount", 3),
                handleAt(0f, 0f, 0f),
                handleAt(0.5f, 0f, 0f),
                handleAt(0f, 0f, 0f));
        ModelPose pose = g.pose();

        assertVector(0f, 1f, 0f, rig.position(pose, "root"), "the first bone stays put");
        assertTrue(
                rig.position(pose, "t2").x > 0.05f,
                "the chain followed the middle handle, got " + rig.position(pose, "t2"));
        // And the curve's ROTATION keys are the SAMPLED ones, not bone i's.
        //
        // The last bone is the one that can say so on its own: the direction correction and the
        // bind-offset are both the identity for it (SplineIk only sets them for i < last), so its
        // final rotation IS the key at the end of the curve — which the sampled build makes the
        // last BONE's bind rotation. Reading key i off bone i instead gives it bone 2's, and on
        // this rig every bone's bind rotation differs by 20°, so the two are 80° apart.
        Quaternionf tipRotation = pose.matrix(rig.skeleton.indexOf("t5"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        assertEquals(1f, Math.abs(tipRotation.dot(bindTip)), 2e-2f, "the last bone took the LAST control point's key");
        assertEquals(
                0.5f,
                rig.position(pose, "t2").distance(rig.position(pose, "t1")),
                0.02f,
                "and the bones kept their lengths");
    }

    /** An end bone that is not below the start bone leaves the pose alone. */
    @Test
    void splineIkWithAnEndOutsideTheStartsBranchDoesNothing() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(rig);
        g.splineIk("thigh", "ik_foot", Map.of(), handleAt(1f, 1f, 0f), handleAt(1f, 1f, 0f));
        assertVector(0f, 0f, 0f, rig.position(g.pose(), "ik_foot"));
    }

    // ------------------------------------------------------------------ Leg IK

    @Test
    void legIKBendsTheLegOntoItsIKFootBone() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(
                rig,
                rig.clip(
                        track("ik_foot", TrackPath.TRANSLATION, 0.3f, -0.7f, 0f),
                        // the IK foot pitched 30° about X: a rotation the leg's twist cannot produce, so the
                        // foot can only have it by being given it
                        track("ik_foot", TrackPath.ROTATION, 0.25881905f, 0f, 0f, 0.96592583f),
                        // a hint of bend at the KNEE so its side is defined: the shin turned 5° about X. Turning
                        // the thigh tilts the whole leg and leaves it straight, and a straight leg with no hinge
                        // axis has no bend direction — Unreal's solve degenerates on it, and so does ours
                        track("shin", TrackPath.ROTATION, 0.04361939f, 0f, 0f, 0.99904822f)));
        LegIKDefinition leg = new LegIKDefinition();
        leg.ikFootBone = BoneName.of("ik_foot");
        leg.fkFootBone = BoneName.of("foot");
        leg.enableKneeTwistCorrection = false;
        g.legIK(Map.of(), leg);
        ModelPose pose = g.pose();
        Vector3f foot = rig.position(pose, "foot");
        Vector3f knee = rig.position(pose, "shin");
        Vector3f hip = rig.position(pose, "thigh");
        assertVector(0.3f, 0.3f, 0f, foot, "the foot is on the IK bone");
        assertEquals(0.5f, knee.distance(hip), EPS);
        assertEquals(0.5f, foot.distance(knee), EPS);
        Quaternionf footRot = pose.matrix(rig.skeleton.indexOf("foot"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        Quaternionf ikRot = pose.matrix(rig.skeleton.indexOf("ik_foot"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        assertTrue(
                footRot.equals(ikRot, 1e-3f), "the FK foot took the IK foot's rotation: " + footRot + " vs " + ikRot);
        LegIKNode node = g.instance.nodesOf(LegIKNode.class).getFirst();
        assertEquals(3, node.bound(g.instance).leg(0).numBones(), "hip, knee, foot");
        assertTrue(node.bound(g.instance).leg(0).wasModified());
    }

    /** The same on hf_man's shape: the FK foot is the marker, the leg is the shin's tail and up. */
    @Test
    void legIKOnATwoJointRigBendsTheShinSoItsTailReachesTheMarker() {
        Rig rig = Rig.marker();
        Graph g = new Graph(
                rig,
                rig.clip(
                        track("ik", TrackPath.TRANSLATION, 0.3f, -0.7f, 0f),
                        track("shin", TrackPath.ROTATION, 0.04361939f, 0f, 0f, 0.99904822f)));
        LegIKDefinition leg = new LegIKDefinition();
        leg.ikFootBone = BoneName.of("ik");
        leg.fkFootBone = BoneName.of("ik");
        leg.lowerBone = BoneName.of("shin");
        leg.enableKneeTwistCorrection = false;
        g.legIK(Map.of(), leg);
        ModelPose pose = g.pose();
        Vector3f tail = pose.matrix(rig.skeleton.indexOf("shin")).transformPosition(new Vector3f(0f, -0.5f, 0f));
        assertVector(0.3f, 0.3f, 0f, tail, "the shin's tail is on the marker");
        assertEquals(0.5f, rig.position(pose, "shin").distance(rig.position(pose, "thigh")), EPS);
        assertVector(0.3f, 0.3f, 0f, rig.position(pose, "ik"), "the marker is where the animation put it");
    }

    /**
     * The snow sword's shape: the foot is its own IK goal, and the shin carries it. A goal written into it in
     * the rig's space (Stride Warping, Foot Placement) leaves its own offset from the shin off the bind's; the solve
     * puts the shin's bind tail on the goal, and the foot has to go there with it. Left alone it hung off the solved
     * shin by the offset it was written at, short of its goal.
     */
    @Test
    void legIKPutsAFootTheShinCarriesOnItsGoal() {
        Rig rig = Rig.carriedFoot();
        // the foot pulled in 0.2 towards the knee and 0.1 forward, as a shortened stride writes it; the shin 5° about X
        // so the bend has a side
        Clip shortened = rig.clip(
                track("foot", TrackPath.TRANSLATION, 0f, -0.3f, 0.1f),
                track("shin", TrackPath.ROTATION, 0.04361939f, 0f, 0f, 0.99904822f));
        Graph control = new Graph(rig, shortened);
        Vector3f goal = rig.position(control.pose(), "foot");

        Graph g = new Graph(rig, shortened);
        LegIKDefinition leg = new LegIKDefinition();
        leg.ikFootBone = BoneName.of("foot");
        leg.fkFootBone = BoneName.of("foot");
        leg.lowerBone = BoneName.of("shin");
        leg.enableKneeTwistCorrection = false;
        g.legIK(Map.of(), leg);
        ModelPose pose = g.pose();
        Vector3f tail = pose.matrix(rig.skeleton.indexOf("shin")).transformPosition(new Vector3f(0f, -0.5f, 0f));
        assertVector(goal.x, goal.y, goal.z, tail, "the shin's tail is on the goal");
        assertVector(goal.x, goal.y, goal.z, rig.position(pose, "foot"), "and so is the foot");
        assertEquals(
                0.5f,
                rig.position(pose, "foot").distance(rig.position(pose, "shin")),
                EPS,
                "hanging off the shin at its own length again");
    }

    /**
     * hf_man's shape again: with no foot bone there is no knee twist correction, whatever the
     * definition says. The correction turns the leg about hip→foot until the FK foot faces the way
     * the IK foot does; here the "FK foot" is the shin and the "IK foot" a marker facing wherever
     * the rigger left it, so the turn would be by an angle that means nothing — which walked
     * hf_man with its knees bent backwards (doc 36 §9.6).
     */
    @Test
    void legIKOnATwoJointRigNeverTwistsTheLegAfterTheMarkersFacing() {
        Rig rig = Rig.marker();
        // the marker a little up, so the leg has to bend; the shin 5° about X, so the pose says
        // which way (a turned thigh would turn the whole leg and leave it straight); and the marker
        // turned 90° about Y, so its forward (+X) points −Z
        Clip turned = rig.clip(
                track("ik", TrackPath.TRANSLATION, 0f, -0.9f, 0f),
                track("ik", TrackPath.ROTATION, 0f, 0.70710677f, 0f, 0.70710677f),
                track("shin", TrackPath.ROTATION, 0.04361939f, 0f, 0f, 0.99904822f));
        LegIKDefinition leg = new LegIKDefinition();
        leg.ikFootBone = BoneName.of("ik");
        leg.fkFootBone = BoneName.of("ik");
        leg.lowerBone = BoneName.of("shin");
        leg.footBoneForwardAxis = BoneAxis.X;
        assertTrue(leg.enableKneeTwistCorrection, "the definition asks for the correction");
        Graph g = new Graph(rig, turned);
        g.legIK(Map.of(), leg);
        ModelPose pose = g.pose();
        Vector3f tail = pose.matrix(rig.skeleton.indexOf("shin")).transformPosition(new Vector3f(0f, -0.5f, 0f));
        Vector3f knee = rig.position(pose, "shin");
        assertVector(
                0f,
                0.1f,
                0f,
                tail,
                "the shin's tail is on the marker (knee " + knee + ", hip " + rig.position(pose, "thigh") + ")");
        assertTrue(Math.abs(knee.z) > 0.1f, "the knee bent the way the pose bent it: " + knee);
        assertTrue(Math.abs(knee.x) < 0.01f, "and was not turned about the leg after the marker's facing: " + knee);
    }

    @Test
    void legIKDropsALegWithFewerThanThreeJoints() {
        Rig rig = Rig.ankle();
        Graph g = new Graph(rig, rig.clip(track("ik_foot", TrackPath.TRANSLATION, 0.3f, -0.7f, 0f)));
        LegIKDefinition leg = new LegIKDefinition();
        leg.ikFootBone = BoneName.of("ik_foot");
        leg.fkFootBone = BoneName.of("shin");
        leg.numBonesInLimb = 1; // shin and thigh: two joints
        g.legIK(Map.of(), leg);
        ModelPose pose = g.pose();
        assertVector(0f, 0f, 0f, rig.position(pose, "foot"), "the pose passed through");
        LegIKNode node = g.instance.nodesOf(LegIKNode.class).getFirst();
        assertEquals(0, node.bound(g.instance).leg(0).numBones(), "the leg was dropped");
    }

    @Test
    void legIKKneeTwistCorrectionTurnsTheLegToTheIKFootsFacing() {
        Rig rig = Rig.ankle();
        // the IK foot turned 90° about Y: its forward (+X) now points −Z
        Clip turned = rig.clip(
                track("ik_foot", TrackPath.TRANSLATION, 0f, -0.9f, 0f),
                track("ik_foot", TrackPath.ROTATION, 0f, 0.70710677f, 0f, 0.70710677f),
                track("shin", TrackPath.ROTATION, 0.04361939f, 0f, 0f, 0.99904822f));
        LegIKDefinition corrected = new LegIKDefinition();
        corrected.ikFootBone = BoneName.of("ik_foot");
        corrected.fkFootBone = BoneName.of("foot");
        corrected.footBoneForwardAxis = BoneAxis.X;
        Graph with = new Graph(rig, turned);
        with.legIK(Map.of(), corrected);
        Vector3f kneeWith = rig.position(with.pose(), "shin");

        LegIKDefinition uncorrected = corrected.copy();
        uncorrected.enableKneeTwistCorrection = false;
        Graph without = new Graph(rig, turned);
        without.legIK(Map.of(), uncorrected);
        Vector3f kneeWithout = rig.position(without.pose(), "shin");

        assertTrue(
                Math.abs(kneeWithout.x) < 0.01f, "without correction the knee stays in the X=0 plane: " + kneeWithout);
        assertTrue(Math.abs(kneeWith.x) > 0.02f, "with it the leg turned about hip→foot: " + kneeWith);
        Quaternionf foot = with.pose()
                .matrix(rig.skeleton.indexOf("foot"))
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        Vector3f forward = foot.transform(new Vector3f(1f, 0f, 0f));
        assertVector(0f, 0f, -1f, forward, "and the foot faces where the IK foot faces");
    }

    // ------------------------------------------------------------------ a bone scaled to nothing

    /**
     * An animation hides a part by scaling its bone to 0 — the snow sword's special hides the whole body so for half a
     * second. Inverting that bone, or reading a turn off it, was NaN, and NaN under a written bone took everything below
     * it with it. Each control, with the root and then a bone in the middle of the chain scaled away, comes out finite.
     */
    @Test
    void everyControlComesOutFiniteWithABoneScaledToNothing() {
        List<String> failed = new ArrayList<>();
        for (String hidden : List.of("hips", "thigh")) {
            Rig rig = Rig.ankle();
            check(
                    failed,
                    "Modify Bone in bone space, " + hidden,
                    rig,
                    hidden,
                    g -> g.modifyBone(
                            "shin",
                            Map.of(
                                    "translationMode", "Additive",
                                    "translationSpace", "BoneSpace",
                                    "pin.translation", new float[] {0.2f, 0f, 0f},
                                    "rotationMode", "Additive",
                                    "rotationSpace", "BoneSpace",
                                    "pin.rotation", new float[] {30f, 0f, 0f})));
            check(
                    failed,
                    "Modify Bone in parent bone space, " + hidden,
                    rig,
                    hidden,
                    g -> g.modifyBone(
                            "shin",
                            Map.of(
                                    "translationMode", "Replace",
                                    "translationSpace", "ParentBoneSpace",
                                    "pin.translation", new float[] {0f, -0.4f, 0f})));
            check(
                    failed,
                    "Modify Bone in component space, " + hidden,
                    rig,
                    hidden,
                    g -> g.modifyBone(
                            "shin", Map.of("rotationMode", "Replace", "pin.rotation", new float[] {0f, 0f, 45f})));
            check(
                    failed,
                    "Two Bone IK, " + hidden,
                    rig,
                    hidden,
                    g -> g.twoBoneIK(
                            "foot",
                            "",
                            Map.of(
                                    "pin.effectorLocation",
                                    new float[] {0.3f, 0.2f, 0f},
                                    "pin.jointTargetLocation",
                                    new float[] {0f, 0.5f, 1f})));
            LegIKDefinition leg = new LegIKDefinition();
            leg.ikFootBone = BoneName.of("ik_foot");
            leg.fkFootBone = BoneName.of("foot");
            check(failed, "Leg IK, " + hidden, rig, hidden, g -> g.legIK(Map.of(), leg));
            check(
                    failed,
                    "Apply Limits, " + hidden,
                    rig,
                    hidden,
                    g -> g.applyLimits(Map.of(), limitOf("shin", -30, 30)));
        }
        for (String hidden : List.of("root", "t1")) {
            Rig rig = Rig.twistedTail();
            check(
                    failed,
                    "FABRIK, " + hidden,
                    rig,
                    hidden,
                    g -> g.fabrik("t4", "root", Map.of("pin.effectorLocation", new float[] {1.2f, 0.6f, 0f})));
            check(
                    failed,
                    "CCD IK, " + hidden,
                    rig,
                    hidden,
                    g -> g.ccdIk(
                            "t4",
                            "root",
                            Map.of("pin.effectorLocation", new float[] {1.2f, 0.6f, 0f}, "maxIterations", 20)));
            check(
                    failed,
                    "Spline IK, " + hidden,
                    rig,
                    hidden,
                    g -> g.splineIk(
                            "root", "t4", Map.of("boneAxis", "Y"), handleAt(0.2f, 0f, 0f), handleAt(0f, 0f, 0f)));
        }
        assertTrue(failed.isEmpty(), "not finite:\n" + String.join("\n", failed));
    }

    private static void check(
            List<String> failed, String what, Rig rig, String hidden, java.util.function.Consumer<Graph> controls) {
        Graph g = new Graph(rig, rig.clip(track(hidden, TrackPath.SCALE, 0f, 0f, 0f)));
        controls.accept(g);
        for (int frame = 0; frame < 3; frame++) {
            g.frame();
        }
        for (int j = 0; j < rig.skeleton.jointCount(); j++) {
            boolean local = Float.isFinite(g.local.tx(j) + g.local.ty(j) + g.local.tz(j))
                    && Float.isFinite(g.local.rx(j) + g.local.ry(j) + g.local.rz(j) + g.local.rw(j))
                    && Float.isFinite(g.local.sx(j) + g.local.sy(j) + g.local.sz(j));
            if (!local || !g.model.matrix(j).isFinite()) {
                failed.add(what + ": " + rig.skeleton.joint(j).name());
                return;
            }
        }
    }

    /** A frame with all three controls allocates nothing, measured against the same graph without them. */
    @Test
    void aFrameOfTheThreeControlsAllocatesNothing() {
        ThreadMXBean threads = threadBean();
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");
        Rig rig = Rig.ankle();
        Clip clip = rig.clip(
                track("ik_foot", TrackPath.TRANSLATION, 0.3f, -0.7f, 0f),
                track("shin", TrackPath.ROTATION, 0.04361939f, 0f, 0f, 0.99904822f));
        Graph with = new Graph(rig, clip);
        with.modifyBone("hips", Map.of("translationMode", "Additive", "pin.translation", new float[] {0f, 0f, 0.01f}));
        with.twoBoneIK(
                "foot",
                "",
                Map.of(
                        "pin.effectorLocation",
                        new float[] {0.2f, 0.3f, 0f},
                        "pin.jointTargetLocation",
                        new float[] {0f, 0.5f, 1f},
                        "allowTwist",
                        false));
        LegIKDefinition leg = new LegIKDefinition();
        leg.ikFootBone = BoneName.of("ik_foot");
        leg.fkFootBone = BoneName.of("foot");
        with.legIK(Map.of("softPercentLength", 0.97f), leg);
        Graph without = new Graph(rig, clip);
        with.pose();
        without.pose();
        long id = Thread.currentThread().threadId();
        long baseline = measure(threads, id, without);
        long controls = measure(threads, id, with);
        long extra = controls - baseline;
        System.out.printf("[ik nodes] three controls: %d bytes/1000 frames over a baseline of %d%n", extra, baseline);
        assertTrue(extra < 8_000, "a thousand frames allocated " + extra + " bytes over the baseline");
    }

    private static long measure(ThreadMXBean threads, long thread, Graph g) {
        for (int i = 0; i < 500; i++) {
            g.frame();
        }
        long before = threads.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 1000; i++) {
            g.frame();
        }
        return threads.getThreadAllocatedBytes(thread) - before;
    }

    private static ThreadMXBean threadBean() {
        java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        return bean instanceof ThreadMXBean sun ? sun : null;
    }

    // ------------------------------------------------------------------ fixtures

    /** A rig and the clip that holds it in its bind pose (plus whatever tracks a test adds). */
    private static final class Rig {
        final Skeleton skeleton;

        private Rig(Skeleton skeleton) {
            this.skeleton = skeleton;
        }

        /** Unreal's shape: hips (0,1,0) → thigh → shin → foot → toe, plus an IK foot bone under the hips. */
        static Rig ankle() {
            Joint[] joints = {
                new Joint("hips", -1),
                new Joint("thigh", 0),
                new Joint("shin", 1),
                new Joint("foot", 2),
                new Joint("toe", 3),
                new Joint("ik_foot", 0)
            };
            LocalPose bind = new LocalPose(joints.length);
            bind.setTranslation(0, 0f, 1f, 0f);
            bind.setTranslation(2, 0f, -0.5f, 0f);
            bind.setTranslation(3, 0f, -0.5f, 0f);
            bind.setTranslation(4, 0f, 0f, 0.2f);
            bind.setTranslation(5, 0f, -1f, 0f);
            return new Rig(new Skeleton(joints, bind));
        }

        /**
         * A tail: {@code root} (0,1,0) → four segments of 0.5 straight down, and a zero-length
         * helper bone sitting exactly on the third — the shape FABRIK exists for and Two Bone IK
         * cannot touch.
         */
        static Rig tail() {
            Joint[] joints = {
                new Joint("root", -1),
                new Joint("t1", 0),
                new Joint("t2", 1),
                new Joint("helper", 2),
                new Joint("t3", 3),
                new Joint("t4", 4)
            };
            LocalPose bind = new LocalPose(joints.length);
            bind.setTranslation(0, 0f, 1f, 0f);
            bind.setTranslation(1, 0f, -0.5f, 0f);
            bind.setTranslation(2, 0f, -0.5f, 0f);
            // the helper is ON t2 — zero length, the case that divides by zero if it enters the chain
            bind.setTranslation(3, 0f, 0f, 0f);
            bind.setTranslation(4, 0f, -0.5f, 0f);
            bind.setTranslation(5, 0f, -0.5f, 0f);
            return new Rig(new Skeleton(joints, bind));
        }

        /**
         * A tail of five 0.5 segments and no helper, with a different bind rotation on every bone — 20° about Z
         * more at each step.
         *
         * <p>Exists because {@link #tail} cannot see a whole class of defect: all its bind
         * rotations are the identity, so a node that reads bone 3's bind rotation where it should
         * read control point 3's produces exactly the right answer. A fixture that makes the
         * interesting case impossible is a fixture that certifies anything.
         */
        static Rig twistedTail() {
            Joint[] joints = {
                new Joint("root", -1),
                new Joint("t1", 0),
                new Joint("t2", 1),
                new Joint("t3", 2),
                new Joint("t4", 3),
                new Joint("t5", 4)
            };
            LocalPose bind = new LocalPose(joints.length);
            bind.setTranslation(0, 0f, 1f, 0f);
            for (int i = 1; i < joints.length; i++) {
                bind.setTranslation(i, 0f, -0.5f, 0f);
                // 20° about Z each, so every bone's bind rotation differs from every other's
                float half = (float) Math.toRadians(10f);
                bind.setRotation(i, 0f, 0f, (float) Math.sin(half), (float) Math.cos(half));
            }
            return new Rig(new Skeleton(joints, bind));
        }

        /** hf_man's shape: root (0,1,0) → thigh → shin (a leaf), and a marker under the root where the shin's tail is. */
        static Rig marker() {
            Joint[] joints = {new Joint("root", -1), new Joint("thigh", 0), new Joint("shin", 1), new Joint("ik", 0)};
            LocalPose bind = new LocalPose(joints.length);
            bind.setTranslation(0, 0f, 1f, 0f);
            bind.setTranslation(2, 0f, -0.5f, 0f);
            bind.setTranslation(3, 0f, -1f, 0f);
            return new Rig(new Skeleton(joints, bind));
        }

        /** The snow sword's shape: root (0,1,0) → thigh → shin → foot, the foot at the shin's tail and nothing below it. */
        static Rig carriedFoot() {
            Joint[] joints = {new Joint("root", -1), new Joint("thigh", 0), new Joint("shin", 1), new Joint("foot", 2)};
            LocalPose bind = new LocalPose(joints.length);
            bind.setTranslation(0, 0f, 1f, 0f);
            bind.setTranslation(2, 0f, -0.5f, 0f);
            bind.setTranslation(3, 0f, -0.5f, 0f);
            return new Rig(new Skeleton(joints, bind));
        }

        /** A clip that holds the root where the bind pose has it, plus the tracks given. */
        Clip clip(Track... extra) {
            List<Track> tracks = new ArrayList<>();
            String root = skeleton.joint(0).name();
            tracks.add(track(root, TrackPath.TRANSLATION, 0f, 1f, 0f));
            tracks.addAll(List.of(extra));
            return new Clip("a", 1f, true, tracks.toArray(new Track[0]), Clip.NO_NOTIFIES, null);
        }

        Vector3f position(ModelPose pose, String bone) {
            return pose.matrix(skeleton.indexOf(bone)).getTranslation(new Vector3f());
        }
    }

    /** {@code Sequence Player(a) → [controls…] → Output}, built up node by node. */
    private static final class Graph {
        final GB g = new GB(IRGraph.ANIMGRAPH);
        final Rig rig;
        final Clip clip;
        final IRNode out;
        IRNode last;
        AnimGraphInstance instance;
        private final LocalPose local;
        private final ModelPose model;

        Graph(Rig rig) {
            this(rig, rig.clip());
        }

        Graph(Rig rig, Clip clip) {
            this.rig = rig;
            this.clip = clip;
            out = g.add(NodeTypeIds.OUTPUT_POSE);
            last = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
            local = new LocalPose(rig.skeleton.jointCount());
            model = new ModelPose(rig.skeleton.jointCount());
        }

        IRNode modifyBone(String bone, Map<String, Object> options) {
            return control(NodeTypeIds.MODIFY_BONE, with(options, "bone", bone));
        }

        IRNode twoBoneIK(String ikBone, String lowerBone, Map<String, Object> options) {
            return control(NodeTypeIds.TWO_BONE_IK, with(with(options, "ikBone", ikBone), "lowerBone", lowerBone));
        }

        IRNode fabrik(String tipBone, String rootBone, Map<String, Object> options) {
            return control(NodeTypeIds.FABRIK, with(with(options, "tipBone", tipBone), "rootBone", rootBone));
        }

        IRNode ccdIk(String tipBone, String rootBone, Map<String, Object> options) {
            return control(NodeTypeIds.CCDIK, with(with(options, "tipBone", tipBone), "rootBone", rootBone));
        }

        IRNode applyLimits(Map<String, Object> options, AngularRangeLimit... rows) {
            StringBuilder packed = new StringBuilder();
            for (AngularRangeLimit row : rows) {
                if (!packed.isEmpty()) {
                    packed.append(';');
                }
                packed.append(AngularRangeLimit.write(row));
            }
            return control(NodeTypeIds.APPLY_LIMITS, with(options, "limits", packed.toString()));
        }

        IRNode splineIk(String startBone, String endBone, Map<String, Object> options, SplineControlPoint... points) {
            StringBuilder packed = new StringBuilder();
            for (SplineControlPoint point : points) {
                if (!packed.isEmpty()) {
                    packed.append(';');
                }
                packed.append(SplineControlPoint.write(point));
            }
            Map<String, Object> all = with(
                    with(with(options, "startBone", startBone), "endBone", endBone),
                    "controlPoints",
                    packed.toString());
            return control(NodeTypeIds.SPLINE_IK, all);
        }

        IRNode legIK(Map<String, Object> options, LegIKDefinition... legs) {
            StringBuilder rows = new StringBuilder();
            for (LegIKDefinition leg : legs) {
                if (!rows.isEmpty()) {
                    rows.append(';');
                }
                rows.append(LegIKDefinition.write(leg));
            }
            return control(NodeTypeIds.LEG_IK, with(options, "legs", rows.toString()));
        }

        /** The live state of an Apply Limits node this graph built — for reading what it did. */
        ApplyLimitsNode.Bound applyLimitsBound(IRNode node) {
            frame();
            var nodes = instance.nodesOf(ApplyLimitsNode.class);
            return nodes.getFirst().bound(instance);
        }

        private IRNode control(String type, Map<String, Object> options) {
            IRNode node = g.add(type, options);
            g.wire(last, "pose", node, "source");
            last = node;
            return node;
        }

        private static Map<String, Object> with(Map<String, Object> options, String key, Object value) {
            Map<String, Object> copy = new LinkedHashMap<>(options);
            copy.put(key, value);
            return copy;
        }

        /** Compiles (once), runs one frame, and hands back the model pose. */
        ModelPose pose() {
            frame();
            return model;
        }

        /** The graph with its output wired — for a test that compiles it itself. */
        IRGraph build() {
            g.wire(last, "pose", out, "result");
            return g.build();
        }

        void frame() {
            if (instance == null) {
                CompileResult result = AnimGraphCompiler.compile(build());
                assertTrue(
                        result.success(),
                        () -> "compile failed: " + result.report().messages());
                instance = AnimGraphBinding.bind(result.graph(), rig.skeleton, resolver(clip))
                        .newInstance();
            }
            instance.update(1f / 60f);
            instance.evaluate(local);
            model.computeFrom(rig.skeleton, local);
        }
    }

    /** A constant track: the same value at 0 and at 1 s. */
    private static Track track(String joint, TrackPath path, float... value) {
        float[] values = new float[value.length * 2];
        System.arraycopy(value, 0, values, 0, value.length);
        System.arraycopy(value, 0, values, value.length, value.length);
        return new Track(joint, path, Interpolation.LINEAR, new float[] {0f, 1f}, values);
    }

    private static void assertVector(float x, float y, float z, Vector3f actual) {
        assertVector(x, y, z, actual, "");
    }

    private static void assertVector(float x, float y, float z, Vector3f actual, String what) {
        assertEquals(x, actual.x, EPS, what + ": x of " + actual);
        assertEquals(y, actual.y, EPS, what + ": y of " + actual);
        assertEquals(z, actual.z, EPS, what + ": z of " + actual);
    }
}

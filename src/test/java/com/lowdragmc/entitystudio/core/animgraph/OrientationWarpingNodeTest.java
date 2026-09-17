package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OrientationWarpingNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Orientation Warping through the compiler, on the shape the node is written for: a root with a
 * spine of two bones above it and an IK foot root with two feet beside it.
 *
 * <p>Every test reads a bone's <b>forward</b> (its −Z in component space, which is forward for every
 * model this project imports) and its position, because those are the two things the node trades
 * against each other: the lower body turns and the upper body does not.
 */
class OrientationWarpingNodeTest {

    private static final float EPS = 2e-3f;
    private static final float DT = 1f / 60f;
    /** cos/sin 45°, for a half-applied quarter turn. */
    private static final float R2 = (float) Math.sqrt(0.5);
    private static final String ANGLE_VAR = "Angle";

    @Test
    void theRootTurnsAndTheSpineTurnsItBackSoTheChestStillFacesForward() {
        Graph g = new Graph();
        g.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f));
        ModelPose pose = g.pose();

        // the whole turn went to the body: the root is round by 90°, +Z at the end of it
        assertVector(-1f, 0f, 0f, g.forward(pose, "root"), "the root turned a quarter");
        // …and the spine gave every degree of it back, so the chest looks where it always did
        assertVector(0f, 0f, -1f, g.forward(pose, "chest"), "the chest still faces forward");
        assertVector(0f, 0f, -1f, g.forward(pose, "spine_02"), "and so does the top of the spine");
    }

    @Test
    void oneWholeTurnIsSharedAlongTheSpineHoweverLongItIs() {
        // two bones take half each; the first is half way round, which is the only way to see that
        // the sharing happened rather than the last bone doing all of it
        Graph g = new Graph();
        g.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f));
        ModelPose pose = g.pose();
        assertVector(-R2, 0f, -R2, g.forward(pose, "spine_01"), "half of the counter-turn, at the first bone");
    }

    /**
     * ⚠️ The property that is easy to get backwards, and that I did: the IK foot root ends up turned
     * by the <b>whole</b> angle at every split, not by {@code 1 − alpha} of it. Unreal turns the root
     * by {@code alpha} — which carries the foot root with it — and then turns the foot root again by
     * {@code 1 − alpha}, so the two always add to one. The split decides <i>where the turn comes
     * from</i> (rotating the body and unwinding the spine, or rotating the IK chain alone), never how
     * far the lower body ends up round. It has to be all of it: that is what "the feet face the way
     * the character is travelling" means.
     */
    @Test
    void theLowerBodyEndsOnTheTravelDirectionWhateverTheSplit() {
        for (float alpha : new float[]{0f, 0.5f, 1f}) {
            Graph g = new Graph();
            g.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", alpha));
            ModelPose pose = g.pose();
            assertVector(-1f, 0f, 0f, g.forward(pose, "ik_foot_root"),
                    "at alpha " + alpha + " the foot root is round by the whole 90°");
            assertVector(0f, 0f, -1f, g.forward(pose, "chest"),
                    "at alpha " + alpha + " the chest still faces forward");
        }
    }

    /**
     * ⚠️ The other half of the same trap: an IK foot is counter-turned by the <b>IK foot root's</b>
     * share only, not by the whole angle. Unreal's comment says why — "these match the root
     * orientation, so don't rotate them, just preserve root rotation" — so a foot follows the body
     * turning (which is the character turning) and ignores the extra turn given to the IK chain
     * alone. What comes out is a foot turned by {@code alpha × angle}: all of it when the body did
     * the work, none of it when the IK chain did.
     */
    @Test
    void anIkFootFollowsTheBodyAndIgnoresTheIkChainsOwnTurn() {
        Graph none = new Graph();
        none.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 0f));
        assertVector(0f, 0f, -1f, none.forward(none.pose(), "ik_foot_l"),
                "the body never turned, so the foot did not either");

        Graph half = new Graph();
        half.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 0.5f));
        assertVector(-R2, 0f, -R2, half.forward(half.pose(), "ik_foot_l"),
                "half the turn was the body's, so the foot came half way round with it");

        Graph all = new Graph();
        all.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f));
        assertVector(-1f, 0f, 0f, all.forward(all.pose(), "ik_foot_l"),
                "all of it was the body's, so the foot came all the way round");
    }

    @Test
    void theAlphaDecidesWhichBonesMoveToGetThere() {
        Graph body = new Graph();
        body.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f));
        assertVector(-1f, 0f, 0f, body.forward(body.pose(), "root"),
                "all of it on the body: the root turns and the spine unwinds");

        Graph feet = new Graph();
        feet.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 0f));
        assertVector(0f, 0f, -1f, feet.forward(feet.pose(), "root"),
                "none of it on the body: the root never moves and only the IK chain turns");

        // ⚠️ The gate: both ends produce the same lower body, so without this the pair above could
        // be two spellings of one behaviour. The bone that tells them apart is the root.
        Graph half = new Graph();
        half.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 0.5f));
        assertVector(-R2, 0f, -R2, half.forward(half.pose(), "root"),
                "half of it on the body puts the root half way round");
    }

    @Test
    void anAngleOfZeroOrAHalfTurnIsRefusedBeforeItTouchesTheRig() {
        for (float angle : new float[]{0f, 180f, -180f}) {
            Graph g = new Graph();
            g.warp(Map.of("pin.orientationAngle", angle, "distributedBoneOrientationAlpha", 1f));
            assertVector(0f, 0f, -1f, g.forward(g.pose(), "root"),
                    "an angle of " + angle + " warps by nothing, as Unreal's IsInvalidWarpingAngleDegrees says");
        }
    }

    @Test
    void aSpineBoneTheRigHasNotStopsTheWholeNode() {
        Graph g = new Graph();
        g.warp(with(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f),
                "spineBones", "bone=spine_01;bone=no_such_bone"));
        assertVector(0f, 0f, -1f, g.forward(g.pose(), "root"),
                "one missing spine bone and the node does nothing — a turn it cannot give back is not half done");
    }

    @Test
    void withNoSpineAtAllItRefusesRatherThanSpinningTheCharacter() {
        Graph g = new Graph();
        g.warp(with(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f),
                "spineBones", ""));
        assertVector(0f, 0f, -1f, g.forward(g.pose(), "root"), "no spine, no warp");
    }

    @Test
    void theFirstFrameSnapsAndTheOnesAfterItInterpolate() {
        Graph g = new Graph();
        g.warpDrivenByVariable(Map.of("distributedBoneOrientationAlpha", 1f, "rotationInterpSpeed", 5f));
        g.setAngle(90f);
        g.pose();
        assertEquals(90f, g.node().bound(g.instance).appliedAngleDegrees(), 0.5f,
                "the first update snaps: interpolating from an angle the node never had is a correction nobody asked for");

        // and once it is running, a change is travelled toward rather than jumped to
        g.setAngle(-90f);
        g.pose();
        float second = g.node().bound(g.instance).appliedAngleDegrees();
        assertTrue(second < 89f && second > -89f,
                "the second frame moved toward the new target without arriving: " + second);
        for (int i = 0; i < 400; i++) {
            g.pose();
        }
        assertEquals(-90f, g.node().bound(g.instance).appliedAngleDegrees(), 1f,
                "and it does arrive, given the frames to do it in");
    }

    @Test
    void theInterpolationStepIsCappedByMaxCorrection() {
        Graph g = new Graph();
        g.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f,
                "rotationInterpSpeed", 1000f, "maxCorrectionDegrees", 30f));
        g.pose();
        float applied = g.node().bound(g.instance).appliedAngleDegrees();
        assertEquals(30f, Math.abs(applied), 0.5f,
                "the total is clamped to the same number that clamps the step, as Unreal does it");
    }

    @Test
    void theAlphaIsNotAppliedTwice() {
        // ⚠️ The node deliberately does NOT scale its angle by the alpha, because this project's
        // base class blends the writes by it. If both did, a half-weight warp would come out at a
        // quarter — which is the whole reason this test exists rather than a comment.
        Graph full = new Graph();
        full.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f));
        Vector3f atFull = full.forward(full.pose(), "root");

        Graph half = new Graph();
        half.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f,
                "alphaInputType", "Float", "pin.alpha", 0.5f));
        Vector3f atHalf = half.forward(half.pose(), "root");

        float fullDegrees = (float) Math.toDegrees(Math.atan2(-atFull.x, -atFull.z));
        float halfDegrees = (float) Math.toDegrees(Math.atan2(-atHalf.x, -atHalf.z));
        assertEquals(90f, fullDegrees, 1f, "a full alpha turns the whole 90°");
        assertEquals(45f, halfDegrees, 2f,
                "half the alpha turns half of it — not a quarter, which is what applying the alpha twice gives");
    }

    /**
     * ⚠️⚠️⚠️ The rig a real glTF export gives you: a helper bone at index 0, the body's root near the
     * end, and the IK chain sorted <b>before</b> the spine. Two faults only this shape can show.
     *
     * <p><b>One:</b> Unreal turns compact pose index 0 because a {@code USkeleton} has exactly one
     * root. Ours can have several top-level bones — on {@code hf_man} index 0 is {@code bei_L} and
     * the bone called {@code Root} is near the end — so copying the {@code 0} turns a helper nobody
     * is skinned to and leaves the body still, with nothing logged anywhere.
     *
     * <p><b>Two:</b> the turns have to be applied parent first. The bones are gathered root, spine,
     * IK foot root, feet; on a rig whose joint order disagrees with that, a bone would otherwise be
     * turned before an ancestor whose delta it needs. On the tidy rig above the two orders happen to
     * agree, so the sort was dead code that no test could see — a mutation that removed it survived,
     * which is how this rig came to exist.
     */
    @Test
    void itFindsTheBodyOnARigWhoseRootIsNotTheFirstBone() {
        MessyGraph g = new MessyGraph();
        g.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f,
                "rootBone", "body_root"));
        ModelPose pose = g.pose();

        assertVector(-1f, 0f, 0f, g.forward(pose, "body_root"), "the named root turned, not bone 0");
        assertVector(0f, 0f, -1f, g.forward(pose, "helper"), "the helper at index 0 was left alone");
        assertVector(0f, 0f, -1f, g.forward(pose, "chest"), "and the spine still gave the turn back");
        assertVector(-1f, 0f, 0f, g.forward(pose, "ik_foot_root"),
                "the IK foot root — gathered after the spine but sorted before it — is round by the whole angle");
    }

    /**
     * ⚠️⚠️ The turns must be applied <b>parent first</b>, and this is the rig that can tell.
     *
     * <p>The bones are gathered root, spine, IK foot root, feet — an order that happens to be
     * parent-first on any tidy rig, which is why removing the sort passed every other test here. It
     * stops being parent-first the moment the IK foot root is an <b>ancestor</b> of the spine and the
     * root bone is something else: the spine is then turned against a pelvis that has not moved yet,
     * and the chest ends up somewhere nobody asked for.
     *
     * <p>Not a contrived shape: {@code ikFootRootBone} is the pelvis on more than one of the shipped
     * characters, and leaving {@link OrientationWarpingSettings#rootBone} empty — the default — puts
     * the root at joint 0, which on a multi-root export is a helper.
     */
    @Test
    void aPelvisThatIsAlsoTheIkFootRootIsTurnedBeforeTheSpineCountersIt() {
        // ⚠️ alpha 0.5, not 0: at 0 the spine's share is 0 and it never enters the list at all, so
        // the order it would have been in cannot be wrong. A fixture that leaves out the bone the
        // test is about is the way the first version of this passed while the sort was deleted.
        AncestorGraph g = new AncestorGraph();
        g.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 0.5f));
        ModelPose pose = g.pose();
        assertVector(-1f, 0f, 0f, g.forward(pose, "pelvis"),
                "the pelvis — the IK foot root, and not under the root bone — took the whole angle");
        assertVector(-R2, 0f, -R2, g.forward(pose, "spine_01"),
                "the first spine bone gave half of it back — which it can only do having seen the pelvis turn first");
        assertVector(0f, 0f, -1f, g.forward(pose, "chest"),
                "and the top of the spine gave the rest, so the chest never moved");
        assertVector(-R2, 0f, -R2, g.forward(pose, "ik_foot_l"),
                "while the foot ends where the body's own share put it");
    }

    // ------------------------------------------------------------------ fixtures

    private static Map<String, Object> with(Map<String, Object> options, String key, Object value) {
        Map<String, Object> copy = new LinkedHashMap<>(options);
        copy.put(key, value);
        return copy;
    }

    /** {@code root → spine_01 → spine_02 → chest}, and {@code root → ik_foot_root → two feet}. */
    private static class Graph {
        final Skeleton skeleton;
        final GB g = new GB(IRGraph.ANIMGRAPH);
        final IRNode out;
        final Matrix4f rigToWorld = new Matrix4f();
        IRNode last;
        IRNode warpNode;
        AnimGraphInstance instance;
        private final LocalPose local;
        private final ModelPose model;

        Graph() {
            this(tidySkeleton());
        }

        private static Skeleton tidySkeleton() {
            Joint[] joints = {
                    new Joint("root", -1), new Joint("spine_01", 0), new Joint("spine_02", 1),
                    new Joint("chest", 2), new Joint("ik_foot_root", 0),
                    new Joint("ik_foot_l", 4), new Joint("ik_foot_r", 4)};
            LocalPose bind = new LocalPose(joints.length);
            bind.setTranslation(0, 0f, 1f, 0f);
            bind.setTranslation(1, 0f, 0.3f, 0f);
            bind.setTranslation(2, 0f, 0.3f, 0f);
            bind.setTranslation(3, 0f, 0.3f, 0f);
            bind.setTranslation(4, 0f, -1f, 0f);
            bind.setTranslation(5, 0.2f, 0f, 0f);
            bind.setTranslation(6, -0.2f, 0f, 0f);
            return new Skeleton(joints, bind);
        }

        Graph(Skeleton skeleton) {
            this.skeleton = skeleton;
            int joints = skeleton.jointCount();
            out = g.add(NodeTypeIds.OUTPUT_POSE);
            last = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
            local = new LocalPose(joints);
            model = new ModelPose(joints);
        }

        IRNode warp(Map<String, Object> options) {
            Map<String, Object> all = new LinkedHashMap<>();
            all.put("spineBones", "bone=spine_01;bone=spine_02");
            all.put("ikFootRootBone", "ik_foot_root");
            all.put("ikFootBones", "bone=ik_foot_l;bone=ik_foot_r");
            all.putAll(options);
            warpNode = g.add(NodeTypeIds.ORIENTATION_WARPING, all);
            g.wire(last, "pose", warpNode, "source");
            last = warpNode;
            return warpNode;
        }

        /**
         * The same node with its angle coming from a graph variable, so a test can move it between
         * frames — which is what a driven node really does, and the only way to see that the first
         * frame snaps and the rest do not.
         */
        IRNode warpDrivenByVariable(Map<String, Object> options) {
            g.var(ANGLE_VAR, com.lowdragmc.entitystudio.core.animgraph.ir.VarType.FLOAT, 0f);
            IRNode angle = g.add(NodeTypeIds.VAR_GET, opts("var", ANGLE_VAR));
            IRNode node = warp(options);
            g.wire(angle, "out", node, "orientationAngle");
            return node;
        }

        /** Moves the variable the pin reads. Compiles the graph first if it has not been. */
        void setAngle(float degrees) {
            if (instance == null) {
                frame();
            }
            instance.setFloat(instance.paramIndex(ANGLE_VAR), degrees);
        }

        OrientationWarpingNode node() {
            return instance.nodesOf(OrientationWarpingNode.class).getFirst();
        }

        /** The bone's forward (−Z) in component space, unit. */
        Vector3f forward(ModelPose pose, String bone) {
            return pose.matrix(skeleton.indexOf(bone))
                    .transformDirection(new Vector3f(0f, 0f, -1f)).normalize();
        }

        Vector3f position(ModelPose pose, String bone) {
            return pose.matrix(skeleton.indexOf(bone)).getTranslation(new Vector3f());
        }

        ModelPose pose() {
            frame();
            return model;
        }

        void frame() {
            if (instance == null) {
                g.wire(last, "pose", out, "result");
                CompileResult result = AnimGraphCompiler.compile(g.build());
                assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
                instance = AnimGraphBinding.bind(result.graph(), skeleton, resolver(bindClip())).newInstance();
            }
            instance.setRigToWorld(rigToWorld);
            instance.update(DT);
            instance.evaluate(local);
            model.computeFrom(skeleton, local);
        }

        /** A clip that holds the rig exactly where the bind pose has it. */
        private Clip bindClip() {
            return new Clip("a", 1f, true, new com.lowdragmc.entitystudio.core.clip.Track[0],
                    Clip.NO_NOTIFIES, null);
        }
    }

    /**
     * A rig shaped like an export rather than like a diagram: {@code helper} at index 0 with no
     * parent, then the IK chain, then the body's own root and its spine — so joint order and the
     * order the node gathers its turns in disagree.
     */
    private static final class MessyGraph extends Graph {
        MessyGraph() {
            super(new Skeleton(new Joint[]{
                    new Joint("helper", -1),            // 0 — a top-level helper, as glTF exports them
                    new Joint("ik_foot_root", -1),      // 1 — the IK chain comes first in the file
                    new Joint("ik_foot_l", 1),
                    new Joint("ik_foot_r", 1),
                    new Joint("body_root", -1),         // 4 — the bone that actually carries the body
                    new Joint("spine_01", 4),
                    new Joint("spine_02", 5),
                    new Joint("chest", 6)},
                    messyBind()));
        }

        private static LocalPose messyBind() {
            LocalPose bind = new LocalPose(8);
            bind.setTranslation(0, 3f, 3f, 0f);     // the helper sits off on its own
            bind.setTranslation(1, 0f, 0f, 0f);
            bind.setTranslation(2, 0.2f, 0f, 0f);
            bind.setTranslation(3, -0.2f, 0f, 0f);
            bind.setTranslation(4, 0f, 1f, 0f);
            bind.setTranslation(5, 0f, 0.3f, 0f);
            bind.setTranslation(6, 0f, 0.3f, 0f);
            bind.setTranslation(7, 0f, 0.3f, 0f);
            return bind;
        }
    }

    /**
     * A helper at joint 0 and a pelvis that is both the IK foot root and the spine's ancestor — so
     * the gather order (root, spine, IK foot root, feet) is NOT parent first.
     */
    private static final class AncestorGraph extends Graph {
        AncestorGraph() {
            super(new Skeleton(new Joint[]{
                    new Joint("helper", -1),        // 0 — where an empty rootBone lands
                    new Joint("pelvis", -1),        // 1 — the IK foot root, above the spine
                    new Joint("spine_01", 1),
                    new Joint("spine_02", 2),
                    new Joint("chest", 3),
                    new Joint("ik_foot_l", 1),
                    new Joint("ik_foot_r", 1)},
                    ancestorBind()));
        }

        private static LocalPose ancestorBind() {
            LocalPose bind = new LocalPose(7);
            bind.setTranslation(0, 3f, 3f, 0f);
            bind.setTranslation(1, 0f, 1f, 0f);
            bind.setTranslation(2, 0f, 0.3f, 0f);
            bind.setTranslation(3, 0f, 0.3f, 0f);
            bind.setTranslation(4, 0f, 0.3f, 0f);
            bind.setTranslation(5, 0.2f, -1f, 0f);
            bind.setTranslation(6, -0.2f, -1f, 0f);
            return bind;
        }

        @Override
        IRNode warp(Map<String, Object> options) {
            Map<String, Object> all = new LinkedHashMap<>();
            all.put("spineBones", "bone=spine_01;bone=spine_02");
            all.put("ikFootRootBone", "pelvis");
            all.put("ikFootBones", "bone=ik_foot_l;bone=ik_foot_r");
            all.putAll(options);
            warpNode = g.add(NodeTypeIds.ORIENTATION_WARPING, all);
            g.wire(last, "pose", warpNode, "source");
            last = warpNode;
            return warpNode;
        }
    }

    private static void assertVector(float x, float y, float z, Vector3f actual, String what) {
        assertEquals(x, actual.x, EPS, what + ": x of " + actual);
        assertEquals(y, actual.y, EPS, what + ": y of " + actual);
        assertEquals(z, actual.z, EPS, what + ": z of " + actual);
    }
}

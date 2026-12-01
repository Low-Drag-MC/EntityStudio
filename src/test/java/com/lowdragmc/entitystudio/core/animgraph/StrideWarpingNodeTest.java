package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.StrideWarpingFootDefinition;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.StrideWarpingNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.LinkedHashMap;
import java.util.Map;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Stride Warping over a body standing with one foot forward and one back: the feet scaled along the
 * direction of travel about a point under their own thigh, the pelvis pulled towards them, and the
 * thighs turned to follow.
 *
 * <p>The rig is flat on purpose — hips at 1, thighs to each side of them, and each foot a bone of
 * its own under the hips, one 0.3 ahead and one 0.3 behind. The stride is therefore 0.6, and a scale
 * of 2 owes exactly 1.2.
 */
class StrideWarpingNodeTest {

    private static final float EPS = 2e-3f;
    private static final float DT = 1f / 60f;
    /** The parts this node does besides scaling, switched off so a test can read the scaling alone. */
    private static final Map<String, Object> SCALING_ONLY = Map.of(
            "compensateIkUsingFkThighRotation", false,
            "clampIkUsingFkLimits", false,
            "pelvisSolver/adjustmentMaxDistance", 0f);

    // ------------------------------------------------------------------ the scaling itself

    @Test
    void theFeetAreScaledAlongTheStrideAboutAPointUnderTheirOwnThigh() {
        Graph g = new Graph();
        g.strideWarping(with(SCALING_ONLY, "pin.strideScale", 2f));
        ModelPose pose = g.pose();
        assertVector(-0.2f, 0f, -0.6f, g.position(pose, "ik_l"), "the forward foot twice as far forward");
        assertVector(0.2f, 0f, 0.6f, g.position(pose, "ik_r"), "and the trailing foot twice as far back");
        // across the stride nothing moves: the scaling is along one direction, not a dilation
        assertEquals(2f, g.node().bound(g.instance).strideScale(), EPS);
    }

    @Test
    void aScaleOfOneIsTheAnimationUntouched() {
        Graph g = new Graph();
        g.strideWarping(with(SCALING_ONLY, "pin.strideScale", 1f));
        ModelPose pose = g.pose();
        assertVector(-0.2f, 0f, -0.3f, g.position(pose, "ik_l"), "where the animation had it");
        assertVector(0.2f, 0f, 0.3f, g.position(pose, "ik_r"));
    }

    @Test
    void halvingTheScaleBringsTheFeetIn() {
        Graph g = new Graph();
        g.strideWarping(with(SCALING_ONLY, "pin.strideScale", 0.5f));
        ModelPose pose = g.pose();
        assertVector(-0.2f, 0f, -0.15f, g.position(pose, "ik_l"), "half the stride");
        assertVector(0.2f, 0f, 0.15f, g.position(pose, "ik_r"));
    }

    /**
     * The scaling happens along one direction and no other: a stride declared across the body finds
     * no distance to scale in a stride that runs along it, and the feet stay where they were. A
     * node that scaled radially — the mistake this shape of code invites — would double both.
     */
    @Test
    void aStrideDeclaredAcrossTheBodyLeavesAForwardStrideAlone() {
        Graph g = new Graph();
        g.strideWarping(with(SCALING_ONLY, "pin.strideScale", 2f, "pin.strideDirection", new float[] {1f, 0f, 0f}));
        ModelPose pose = g.pose();
        assertVector(-0.2f, 0f, -0.3f, g.position(pose, "ik_l"), "nothing to scale across the body");
        assertVector(0.2f, 0f, 0.3f, g.position(pose, "ik_r"));
    }

    /**
     * On flat ground the thigh may as well not be dropped onto the floor at all: the drop is
     * along gravity, the scaling is along a horizontal stride, and a change that is entirely
     * vertical does not move a horizontal projection. Tilt the floor and the stride tilts with it,
     * and then where the thigh lands decides where the foot goes.
     */
    @Test
    void onASlopeTheScalingIsCentredWhereTheThighLandsOnIt() {
        Graph g = new Graph();
        g.strideWarping(with(
                SCALING_ONLY,
                "pin.strideScale",
                2f,
                "floorNormalDirection/mode",
                "ComponentSpace",
                "floorNormalDirection/vector",
                new float[] {0f, 0.9397f, 0.342f}));
        ModelPose pose = g.pose();
        // the stride laid on a 20° slope is (0, 0.342, -0.940); the left thigh dropped onto the
        // plane through its foot lands at (-0.2, -0.109, 0), and the foot doubles away from there
        assertVector(-0.2f, 0.109f, -0.6f, g.position(pose, "ik_l"), "doubled along the slope");
    }

    // ------------------------------------------------------------------ the pelvis and the thighs

    @Test
    void thePelvisIsPulledTowardsTheFeetItCanNoLongerReach() {
        Graph g = new Graph();
        g.strideWarping(Map.of("pin.strideScale", 2f, "compensateIkUsingFkThighRotation", false));
        // the spring needs a moment; the pull is towards the feet, which have gone out sideways
        for (int i = 0; i < 180; i++) {
            g.frame();
        }
        float hips = g.position(g.pose(), "hips").y;
        assertTrue(hips < 1f - 0.02f, "the hips came down so the legs still reach: " + hips);
        assertTrue(hips > 1f - 0.11f, "but no further than MaxDistance lets them: " + hips);
    }

    @Test
    void withNoRoomToMoveThePelvisStaysWhereTheAnimationHadIt() {
        Graph g = new Graph();
        g.strideWarping(with(SCALING_ONLY, "pin.strideScale", 2f));
        for (int i = 0; i < 180; i++) {
            g.frame();
        }
        assertEquals(1f, g.position(g.pose(), "hips").y, EPS, "MaxDistance 0: the pull-down cannot move it");
    }

    /**
     * {@code bClampIKUsingFKLimits}: the warp may not put a foot further from its thigh than the
     * animation's own leg reached, or a leg that was bent comes out straight and still short.
     */
    @Test
    void theWarpedFootIsNeverFurtherFromItsThighThanTheAnimationsWas() {
        Graph free = new Graph();
        free.strideWarping(with(SCALING_ONLY, "pin.strideScale", 2f));
        float reached = free.position(free.pose(), "ik_l").distance(free.position(free.pose(), "thigh_l"));

        Graph clamped = new Graph();
        clamped.strideWarping(Map.of("pin.strideScale", 2f, "pelvisSolver/adjustmentMaxDistance", 0f));
        ModelPose pose = clamped.pose();
        float animated = clamped.position(pose, "fk_l").distance(clamped.position(pose, "thigh_l"));
        float clampedLength = clamped.position(pose, "ik_l").distance(clamped.position(pose, "thigh_l"));
        assertTrue(reached > animated + 0.05f, "unclamped, the warp over-reaches: " + reached + " over " + animated);
        assertEquals(animated, clampedLength, EPS, "clamped, it stops at the animation's own reach");
    }

    // ------------------------------------------------------------------ Graph mode

    /**
     * Graph mode's whole point: the scale is the body's speed over the animation's own. A clip that
     * travels 3 blocks a second under a body going 6 warps to twice the stride.
     */
    @Test
    void graphModeTakesTheRatioOfTheBodysSpeedToTheAnimationsOwn() {
        Graph g = new Graph(3f);
        g.strideWarping(with(SCALING_ONLY, "mode", "Graph", "pin.locomotionSpeed", 6f));
        g.pose();
        ModelPose pose = g.pose();
        assertEquals(2f, g.node().bound(g.instance).strideScale(), 0.05f, "six over three");
        assertVector(-0.2f, 0f, -0.6f, g.position(pose, "ik_l"), "and the stride doubled with it");
    }

    @Test
    void graphModeWritesTheWarpedTravelBackIntoTheRootMotion() {
        Graph g = new Graph(3f);
        g.strideWarping(with(SCALING_ONLY, "mode", "Graph", "pin.locomotionSpeed", 6f));
        g.pose();
        g.pose();
        float[] motion = new float[4];
        g.instance.peekRootMotion(motion);
        // the clip travels 3 blocks a second along the rig's forward (-z), so a frame is -0.05;
        // warped to twice the stride it is -0.1
        assertEquals(
                -2f * 3f * DT,
                motion[2],
                5e-3f,
                "what the body is told it travelled is what the feet were made to cover: " + motion[2]);
    }

    @Test
    void graphModeHoldsAtOneWhenTheAnimationBarelyMoves() {
        Graph g = new Graph(0.01f); // under MinRootMotionSpeedThreshold (0.1)
        g.strideWarping(with(SCALING_ONLY, "mode", "Graph", "pin.locomotionSpeed", 6f));
        g.pose();
        ModelPose pose = g.pose();
        assertEquals(1f, g.node().bound(g.instance).strideScale(), EPS, "nothing to take a ratio against");
        assertVector(-0.2f, 0f, -0.3f, g.position(pose, "ik_l"), "so the animation is left alone");
    }

    /**
     * Under the default mode too. Unreal samples a sequence's root motion into the pose's attributes whatever the
     * blueprint's root motion mode ({@code UAnimSequence::GetAnimationPose}), and Graph mode reads it there; the mode
     * decides only whether the body moves by it. Ours handed the graph only what drove the owner, so under Montages
     * Only, the default and what every character here runs, Graph mode found nothing and held at 1.
     */
    @Test
    void graphModeReadsTheAnimationsTravelUnderMontagesOnly() {
        Graph g = new Graph(3f, 0f, -1f, RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY);
        g.strideWarping(with(SCALING_ONLY, "mode", "Graph", "pin.locomotionSpeed", 6f));
        g.pose();
        ModelPose pose = g.pose();
        assertEquals(2f, g.node().bound(g.instance).strideScale(), 0.05f, "six over three, as under Everything");
        assertVector(-0.2f, 0f, -0.6f, g.position(pose, "ik_l"), "and the stride doubled with it");
        assertFalse(g.instance.consumeRootMotion(new float[4]), "while none of it moves the owner");
    }

    /**
     * Graph mode strides where the animation goes, whatever the direction pin says
     * ({@code FAnimNode_StrideWarping::EvaluateSkeletalControl_AnyThread}): a clip travelling sideways is a stride
     * across the body, which a stride along it has nothing to scale on. A four-way walk blended at 45° strides along
     * its own diagonal.
     */
    @Test
    void graphModeStridesAlongTheAnimationsOwnTravel() {
        Graph sideways = new Graph(3f, 1f, 0f, RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY);
        sideways.strideWarping(with(SCALING_ONLY, "mode", "Graph", "pin.locomotionSpeed", 6f));
        sideways.pose();
        ModelPose pose = sideways.pose();
        assertVector(
                1f,
                0f,
                0f,
                sideways.node().bound(sideways.instance).strideDirection(new Vector3f()),
                "across the body, as the clip travels — not the pin's forward");
        assertEquals(2f, sideways.node().bound(sideways.instance).strideScale(), 0.05f);
        assertVector(-0.2f, 0f, -0.3f, sideways.position(pose, "ik_l"), "a forward stride has nothing across it");
        assertVector(0.2f, 0f, 0.3f, sideways.position(pose, "ik_r"));

        // the control: the same clip in Manual mode keeps the pin's forward, and doubles the forward stride
        Graph manual = new Graph(3f, 1f, 0f, RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY);
        manual.strideWarping(with(SCALING_ONLY, "pin.strideScale", 2f));
        assertVector(-0.2f, 0f, -0.6f, manual.position(manual.pose(), "ik_l"), "the pin's direction, scaled");
    }

    /**
     * The travel of its own branch, at full weight — Unreal's attribute as it reaches the node. A graph's
     * travel is one sum weighted by everything above each player, so read whole, a warp under a blend that gives its
     * branch half the pose read half the speed and doubled the stride (4 here, where the right answer is 2): every
     * slot fading the walk out for a montage did that to the legs for as long as it faded.
     */
    @Test
    void graphModeReadsItsOwnBranchAtFullWeight() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Alpha", VarType.FLOAT, 0.5f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode walking = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        Map<String, Object> options =
                new LinkedHashMap<>(with(SCALING_ONLY, "mode", "Graph", "pin.locomotionSpeed", 6f));
        options.put("pelvisBone", "hips");
        options.put("feet", Graph.foot("l") + ";" + Graph.foot("r"));
        IRNode warp = g.add(NodeTypeIds.STRIDE_WARPING, options);
        IRNode standing = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "b"));
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode alpha = g.add(NodeTypeIds.VAR_GET, opts("var", "Alpha"));
        g.wire(walking, "pose", warp, "source");
        g.wire(standing, "pose", blend, "a");
        g.wire(warp, "pose", blend, "b");
        g.wire(alpha, "out", blend, "alpha");
        g.wire(blend, "pose", out, "result");
        CompileResult result =
                AnimGraphCompiler.compile(g.build().withRootMotionMode(RootMotionMode.ROOT_MOTION_FROM_EVERYTHING));
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        Skeleton skeleton = rig();
        Clip still = new Clip("b", 1f, true, new Track[0], Clip.NO_NOTIFIES, null);
        AnimGraphInstance instance = AnimGraphBinding.bind(
                        result.graph(), skeleton, resolver(walker(3f, 0f, -1f).withRootMotionEnabled(true), still))
                .newInstance();
        LocalPose local = new LocalPose(skeleton.jointCount());
        for (int i = 0; i < 2; i++) {
            instance.update(DT);
            instance.evaluate(local);
        }
        StrideWarpingNode node = instance.nodesOf(StrideWarpingNode.class).getFirst();
        assertEquals(2f, node.bound(instance).strideScale(), 0.05f, "six over three, half the pose or not");
    }

    /** The hf_man and spider walks are authored in place: this is the case they hit. */
    @Test
    void graphModeOnAClipWithNoRootMotionDoesNothingAtAll() {
        Graph g = new Graph(); // no root motion track
        g.strideWarping(with(SCALING_ONLY, "mode", "Graph", "pin.locomotionSpeed", 6f));
        ModelPose pose = g.pose();
        assertVector(-0.2f, 0f, -0.3f, g.position(pose, "ik_l"), "the pose is the animation's");
        assertFalse(g.node().bound(g.instance).didWarp(), "and the node says it did nothing");

        Graph asked = new Graph();
        asked.strideWarping(
                with(SCALING_ONLY, "mode", "Graph", "pin.locomotionSpeed", 6f, "disableIfMissingRootMotion", false));
        asked.pose();
        assertEquals(
                1f,
                asked.node().bound(asked.instance).strideScale(),
                EPS,
                "told to run anyway, it runs — at a scale of 1, which is the same pose by another route");
        assertTrue(asked.node().bound(asked.instance).didWarp());
    }

    // ------------------------------------------------------------------ the floor

    /**
     * {@code bOrientStrideDirectionUsingFloorNormal}: the stride is laid flat on the floor before
     * anything is scaled along it, so a body on a slope strides along the slope.
     */
    @Test
    void theStrideDirectionIsLaidFlatOnTheFloor() {
        Graph g = new Graph();
        g.strideWarping(with(
                SCALING_ONLY,
                "pin.strideScale",
                2f,
                "floorNormalDirection/mode",
                "ComponentSpace",
                "floorNormalDirection/vector",
                new float[] {0f, 0.9397f, 0.342f}));
        g.pose();
        Vector3f direction = g.node().bound(g.instance).strideDirection(new Vector3f());
        // a floor tilted 20° about x, and a stride along -z: the direction tips into the slope
        assertEquals(0f, direction.x, EPS);
        assertEquals(
                20f,
                (float) Math.toDegrees(Math.atan2(direction.y, -direction.z)),
                1f,
                "laid on the slope: " + direction);

        Graph flat = new Graph();
        flat.strideWarping(with(
                SCALING_ONLY,
                "pin.strideScale",
                2f,
                "orientStrideDirectionUsingFloorNormal",
                false,
                "floorNormalDirection/mode",
                "ComponentSpace",
                "floorNormalDirection/vector",
                new float[] {0f, 0.9397f, 0.342f}));
        flat.pose();
        Vector3f asAuthored = flat.node().bound(flat.instance).strideDirection(new Vector3f());
        assertEquals(0f, asAuthored.y, EPS, "not asked to, it stays as the author gave it");
    }

    // ------------------------------------------------------------------ the fixture

    private static Map<String, Object> with(Map<String, Object> base, Object... kv) {
        Map<String, Object> all = new LinkedHashMap<>(base);
        for (int i = 0; i < kv.length; i += 2) {
            all.put((String) kv[i], kv[i + 1]);
        }
        return all;
    }

    /** {@code Sequence Player(a) → Stride Warping → Output}. */
    private static final class Graph {
        final GB g = new GB(IRGraph.ANIMGRAPH);
        final Skeleton skeleton = rig();
        final Clip clip;
        final IRNode out;
        final Matrix4f rigToWorld = new Matrix4f();
        final RootMotionMode mode;
        IRNode last;
        AnimGraphInstance instance;
        private final LocalPose local;
        private final ModelPose model;

        Graph() {
            this(0f);
        }

        /** {@code travelPerSecond} of root motion along the rig's forward, or none at 0. */
        Graph(float travelPerSecond) {
            this(travelPerSecond, 0f, -1f, RootMotionMode.ROOT_MOTION_FROM_EVERYTHING);
        }

        /**
         * {@code travelPerSecond} along {@code (dx, 0, dz)}, under {@code mode} — under a mode that puts the travel
         * back in the pose, locked to its spot and with its root motion enabled, as the snow sword's walks are: the
         * assertions are about the feet, a root walking off would carry every bone with it. Root motion enabled under
         * every mode: a clip with it off hands the graph nothing under any (Unreal's {@code HasRootMotion}).
         */
        Graph(float travelPerSecond, float dx, float dz, RootMotionMode mode) {
            this.mode = mode;
            Clip walking = travelPerSecond > 0f ? walker(travelPerSecond, dx, dz) : still();
            clip = mode.keepsInPose()
                    ? walking.withForceRootLock(true).withRootMotionEnabled(true)
                    : walking.withRootMotionEnabled(true);
            out = g.add(NodeTypeIds.OUTPUT_POSE);
            last = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
            local = new LocalPose(skeleton.jointCount());
            model = new ModelPose(skeleton.jointCount());
        }

        IRNode strideWarping(Map<String, Object> options) {
            Map<String, Object> all = new LinkedHashMap<>();
            all.put("pelvisBone", "hips");
            all.putAll(options);
            all.put("feet", foot("l") + ";" + foot("r"));
            IRNode node = g.add(NodeTypeIds.STRIDE_WARPING, all);
            g.wire(last, "pose", node, "source");
            last = node;
            return node;
        }

        private static String foot(String side) {
            StrideWarpingFootDefinition definition = new StrideWarpingFootDefinition();
            definition.ikFootBone = BoneName.of("ik_" + side);
            definition.fkFootBone = BoneName.of("fk_" + side);
            definition.thighBone = BoneName.of("thigh_" + side);
            return StrideWarpingFootDefinition.write(definition);
        }

        StrideWarpingNode node() {
            return instance.nodesOf(StrideWarpingNode.class).getFirst();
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
                CompileResult result = AnimGraphCompiler.compile(g.build().withRootMotionMode(mode));
                assertTrue(
                        result.success(),
                        () -> "compile failed: " + result.report().messages());
                instance = AnimGraphBinding.bind(result.graph(), skeleton, resolver(clip))
                        .newInstance();
            }
            instance.setRigToWorld(rigToWorld);
            instance.update(DT);
            instance.evaluate(local);
            model.computeFrom(skeleton, local);
        }
    }

    /**
     * Hips at 1, a thigh either side of them, and each foot its own bone under the hips — the left
     * 0.3 forward ({@code -z}) and the right 0.3 back. The IK feet start where the FK feet are, as a
     * pose arriving from an animation has them.
     */
    private static Skeleton rig() {
        Joint[] joints = {
            new Joint("hips", -1),
            new Joint("thigh_l", 0),
            new Joint("thigh_r", 0),
            new Joint("fk_l", 0),
            new Joint("fk_r", 0),
            new Joint("ik_l", 0),
            new Joint("ik_r", 0)
        };
        LocalPose bind = new LocalPose(joints.length);
        bind.setTranslation(0, 0f, 1f, 0f);
        bind.setTranslation(1, -0.2f, 0f, 0f);
        bind.setTranslation(2, 0.2f, 0f, 0f);
        bind.setTranslation(3, -0.2f, -1f, -0.3f);
        bind.setTranslation(4, 0.2f, -1f, 0.3f);
        bind.setTranslation(5, -0.2f, -1f, -0.3f);
        bind.setTranslation(6, 0.2f, -1f, 0.3f);
        return new Skeleton(joints, bind);
    }

    /** A clip that holds the bind pose and carries no root motion. */
    private static Clip still() {
        return new Clip("a", 1f, true, new Track[0], Clip.NO_NOTIFIES, null);
    }

    /**
     * The same pose, with the root travelling {@code speed} blocks a second along {@code (dx, 0, dz)} at the hips'
     * own height, as the importer lifts it — which is the height a lock holds.
     */
    private static Clip walker(float speed, float dx, float dz) {
        Track travel =
                new Track("hips", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 1f, 0f, dx * speed, 1f, dz * speed
                });
        return new Clip("a", 1f, true, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f));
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

package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementLegDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe;
import com.lowdragmc.entitystudio.core.animgraph.control.LegIKDefinition;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.FootPlacementNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Foot Placement through the compiler, on a leg bent so its foot hangs 0.2 above the rig's origin
 * plane (hip at 1, thigh and shin 0.5 each, the knee bent so hip→foot is 0.8), over a ground the
 * test moves: down, up, in a step, and under an entity that walks. Every test reads the IK foot
 * bone the node wrote, and the last ones read the FK foot a Leg IK bent onto it.
 */
class FootPlacementNodeTest {

    private static final float EPS = 2e-3f;
    private static final float DT = 1f / 60f;

    // ------------------------------------------------------------------ the ground under the foot

    @Test
    void theFootFollowsTheGroundDownKeepingTheHeightTheAnimationGaveIt() {
        Graph g = new Graph(Rig.ankle(), 0.8f);
        g.ground.height = -0.05f;
        g.footPlacement(Map.of());
        assertVector(0f, 0.15f, 0f, g.rig.position(g.pose(), "ik_foot"), "0.2 above a ground at -0.05");
        assertEquals(0.2f, g.node().bound(g.instance).leg(0).distanceToPlant(), EPS, "the animation's own height");
        assertTrue(g.node().bound(g.instance).leg(0).groundFound(), "the probe hit");
    }

    @Test
    void butNotPastWhatTheLegCanReach() {
        Graph g = new Graph(Rig.ankle(), 0.8f);
        g.ground.height = -0.5f;
        g.footPlacement(Map.of());
        // hip→foot would be 1.3 of a 1.0 leg; the animation reaches 0.8 and MaxExtensionRatio 0.5 allows half the rest
        assertVector(0f, 0.1f, 0f, g.rig.position(g.pose(), "ik_foot"), "pulled back to 0.9 from the hip");
        assertEquals(1f, g.node().bound(g.instance).leg(0).limbLength(), EPS, "thigh and shin");
    }

    @Test
    void aRaisedGroundLiftsTheFootAndAWallOfItStopsAtTheHipsMinimum() {
        Graph up = new Graph(Rig.ankle(), 0.8f);
        up.ground.height = 0.3f;
        up.footPlacement(Map.of());
        assertVector(0f, 0.5f, 0f, up.rig.position(up.pose(), "ik_foot"), "0.2 above a ground at 0.3");

        Graph wall = new Graph(Rig.ankle(), 0.8f);
        wall.ground.height = 0.9f;
        wall.footPlacement(Map.of());
        // 1.1 would leave 0.1 of leg; MinExtensionRatio 0.2 keeps 0.2, so the foot stops at 0.8
        assertVector(0f, 0.8f, 0f, wall.rig.position(wall.pose(), "ik_foot"), "held at the minimum extension");
    }

    @Test
    void noGroundWithinTheProbeMeansTheMoversFloor() {
        Graph g = new Graph(Rig.ankle(), 0.8f);
        g.ground.height = -3f;   // below the probe's end
        g.rigToWorld.translation(0f, 0.5f, 0f);   // the rig stands half a block up in the world
        g.footPlacement(Map.of());
        assertVector(0f, 0.2f, 0f, g.rig.position(g.pose(), "ik_foot"),
                "the floor the mover stands on is the rig's origin plane, wherever that is in the world");
        assertFalse(g.node().bound(g.instance).leg(0).groundFound());
    }

    @Test
    void aStepAppearingUnderTheFootIsSprungNotSnapped() {
        Graph g = new Graph(Rig.ankle(), 0.8f);
        g.ground.height = 0f;
        g.footPlacement(Map.of());
        g.pose();
        g.frame();
        assertVector(0f, 0.2f, 0f, g.rig.position(g.pose(), "ik_foot"), "on the ground");
        g.ground.height = 0.3f;
        Vector3f first = g.rig.position(g.pose(), "ik_foot");
        // the plane springs from 0 towards 0.3, and the penetration limit (0.1) keeps it within 0.1 of the ground
        assertEquals(0.4f, first.y, EPS, "one frame in: as deep into the step as MaxGroundPenetration allows: " + first);
        for (int i = 0; i < 90; i++) {
            g.frame();
        }
        assertVector(0f, 0.5f, 0f, g.rig.position(g.pose(), "ik_foot"), "settled on the step");

        Graph snap = new Graph(Rig.ankle(), 0.8f);
        snap.ground.height = 0f;
        snap.footPlacement(Map.of("interpolationSettings/enableFloorInterpolation", false));
        snap.pose();
        snap.ground.height = 0.3f;
        assertVector(0f, 0.5f, 0f, snap.rig.position(snap.pose(), "ik_foot"), "without the spring it is there at once");
    }

    @Test
    void withMoreRoomToSinkTheSpringShowsMoreOfItsCurve() {
        Graph g = new Graph(Rig.ankle(), 0.8f);
        g.ground.height = 0f;
        g.footPlacement(Map.of("traceSettings/maxGroundPenetration", -1f));
        g.pose();
        g.ground.height = 0.3f;
        float first = g.rig.position(g.pose(), "ik_foot").y;
        assertTrue(first > 0.2f && first < 0.4f, "one frame of a 1000-stiffness spring: " + first);
        float second = g.rig.position(g.pose(), "ik_foot").y;
        assertTrue(second > first, "still rising: " + second);
    }

    // ------------------------------------------------------------------ the lock

    @Test
    void aPlantedFootStaysInTheWorldWhileTheBodyWalksThenLetsGoAndReplants() {
        Graph g = new Graph(Rig.ankle(), 0.92f);   // the foot 0.08 above the ground: within DistanceToGround
        g.ground.height = 0f;
        g.footPlacement(Map.of("plantSpeedMode", "Graph"));
        g.pose();
        FootPlacementNode.Leg leg = g.node().bound(g.instance).leg(0);
        assertEquals(FootPlacementNode.PlantType.Planted, leg.plantType(), "still, low: planted on the first frame");
        for (int step = 1; step <= 2; step++) {
            g.rigToWorld.translation(0.1f * step, 0f, 0f);
            assertVector(-0.1f * step, 0.08f, 0f, g.rig.position(g.pose(), "ik_foot"),
                    "the body moved " + step + " tenths, the foot stayed put in the world");
            assertEquals(FootPlacementNode.PlantType.Planted, leg.plantType());
        }
        // three tenths out the leg would be 0.968 long: past the 0.96 MaxExtensionRatio allows on a
        // 0.92 reach, so the heel lifts and the foot comes back towards the hip by the difference
        g.rigToWorld.translation(0.3f, 0f, 0f);
        Vector3f stretched = g.rig.position(g.pose(), "ik_foot");
        assertEquals(FootPlacementNode.PlantType.Planted, leg.plantType(), "still planted");
        assertEquals(0.96f, stretched.distance(0f, 1f, 0f), EPS, "held at the leg's allowed reach: " + stretched);
        assertTrue(stretched.x > -0.3f && stretched.x < -0.29f, "pulled a little towards the hip: " + stretched);
        g.rigToWorld.translation(0.4f, 0f, 0f);   // past the unplant radius of 0.35
        Vector3f released = g.rig.position(g.pose(), "ik_foot");
        assertEquals(FootPlacementNode.PlantType.Unplanted, leg.plantType(), "dragged too far: let go");
        assertTrue(released.x > -0.3f && released.x < -0.2f, "springing back from -0.3: " + released);
        for (int i = 0; i < 60; i++) {
            g.frame();
        }
        Vector3f settled = g.rig.position(g.pose(), "ik_foot");
        assertEquals(FootPlacementNode.PlantType.Replanted, leg.plantType(), "back within the replant radius: planted again");
        assertTrue(Math.abs(settled.x) <= 0.35f * 0.35f + 0.01f && Math.abs(settled.x) > 0.05f,
                "held where it replanted, inside the replant radius: " + settled);
    }

    @Test
    void aFastOrHighFootDoesNotPlant() {
        Graph high = new Graph(Rig.ankle(), 0.8f);   // 0.2 above: past DistanceToGround
        high.ground.height = 0f;
        high.footPlacement(Map.of("plantSpeedMode", "Graph"));
        high.pose();
        assertEquals(FootPlacementNode.PlantType.Unplanted, high.node().bound(high.instance).leg(0).plantType());
        high.rigToWorld.translation(0.1f, 0f, 0f);
        assertVector(0f, 0.2f, 0f, high.rig.position(high.pose(), "ik_foot"), "and follows the body");

        Graph manual = new Graph(Rig.ankle(), 0.92f);   // low, but Manual speed with no curve reads the threshold
        manual.ground.height = 0f;
        manual.footPlacement(Map.of());
        manual.pose();
        assertEquals(FootPlacementNode.PlantType.Unplanted, manual.node().bound(manual.instance).leg(0).plantType(),
                "no speed curve: assumed moving");

        Graph unlocked = new Graph(Rig.ankle(), 0.92f);
        unlocked.ground.height = 0f;
        unlocked.footPlacement(Map.of("plantSpeedMode", "Graph", "plantSettings/lockType", "Unlocked"));
        unlocked.pose();
        assertEquals(FootPlacementNode.PlantType.Unplanted, unlocked.node().bound(unlocked.instance).leg(0).plantType(),
                "Unlocked never plants");
    }

    @Test
    void aDisableLockCurveKeepsTheFootFreeAndADisableLegCurveHandsItBackToTheAnimation() {
        Rig rig = Rig.ankle();
        Clip clip = rig.bent(0.92f, new ClipCurve("NoLock", Interpolation.LINEAR, new float[]{0f, 1f}, new float[]{1f, 1f}));
        Graph g = new Graph(rig, clip);
        g.ground.height = 0f;
        FootPlacementLegDefinition leg = Graph.ankleLeg();
        leg.disableLockCurveName = "NoLock";
        g.footPlacement(Map.of("plantSpeedMode", "Graph"), leg);
        g.pose();
        g.rigToWorld.translation(0.1f, 0f, 0f);
        assertVector(0f, 0.08f, 0f, g.rig.position(g.pose(), "ik_foot"), "lock alpha 0: the foot goes with the body");
        assertEquals(FootPlacementNode.PlantType.Unplanted, g.node().bound(g.instance).leg(0).plantType(),
                "and it never counted as planted — Unreal's WantsToPlant says no at lock alpha 0");

        Clip off = rig.bent(0.8f, new ClipCurve("NoLeg", Interpolation.LINEAR, new float[]{0f, 1f}, new float[]{1f, 1f}));
        Graph disabled = new Graph(rig, off);
        disabled.ground.height = -0.05f;
        FootPlacementLegDefinition legOff = Graph.ankleLeg();
        legOff.disableLegCurveName = "NoLeg";
        disabled.footPlacement(Map.of(), legOff);
        assertVector(0f, 0.2f, 0f, disabled.rig.position(disabled.pose(), "ik_foot"), "the leg is the animation's");
    }

    @Test
    void goingIrrelevantAndBackStartsAfresh() {
        Graph g = new Graph(Rig.ankle(), 0.92f);
        g.ground.height = 0f;
        g.footPlacement(Map.of("plantSpeedMode", "Graph", "lodThreshold", 0));
        g.pose();
        g.rigToWorld.translation(0.1f, 0f, 0f);
        g.pose();
        g.rigToWorld.translation(0.2f, 0f, 0f);
        assertVector(-0.2f, 0.08f, 0f, g.rig.position(g.pose(), "ik_foot"), "planted, the body two tenths on");
        g.instance.setLodLevel(1);   // gated off for a frame: the pose passes through
        assertVector(0f, 0.08f, 0f, g.rig.position(g.pose(), "ik_foot"));
        g.instance.setLodLevel(0);
        // back: a fresh start plants where the foot is NOW, not where it was held
        assertVector(0f, 0.08f, 0f, g.rig.position(g.pose(), "ik_foot"), "no memory of the old plant");
        assertEquals(FootPlacementNode.PlantType.Planted, g.node().bound(g.instance).leg(0).plantType());
    }

    // ------------------------------------------------------------------ the rigs and the pipeline

    @Test
    void aLegWhoseFootIsTheShinsTailIsPlacedTheSameWay() {
        Graph g = new Graph(Rig.marker(), 0.8f);
        g.ground.height = -0.05f;
        FootPlacementLegDefinition leg = new FootPlacementLegDefinition();
        leg.fkFootBone = BoneName.of("ik");
        leg.lowerBone = BoneName.of("shin");
        leg.ikFootBone = BoneName.of("ik");
        g.footPlacement(Map.of("pelvisBone", "root"), leg);
        assertVector(0f, 0.15f, 0f, g.rig.position(g.pose(), "ik"), "the marker put 0.2 above the ground");
        FootPlacementNode.Leg bound = g.node().bound(g.instance).leg(0);
        assertEquals(1f, bound.limbLength(), EPS, "the tail counts as a link");
        assertVector(0f, 0.2f, 0f, bound.fkFoot(new Vector3f()), "the FK foot is the shin's tail");
    }

    @Test
    void aLegIKAfterItBendsTheLegOntoThePlacedFoot() {
        Graph g = new Graph(Rig.ankle(), 0.8f);
        g.ground.height = -0.05f;
        g.footPlacement(Map.of());
        LegIKDefinition leg = new LegIKDefinition();
        leg.ikFootBone = BoneName.of("ik_foot");
        leg.fkFootBone = BoneName.of("foot");
        g.legIK(leg);
        ModelPose pose = g.pose();
        assertVector(0f, 0.15f, 0f, g.rig.position(pose, "ik_foot"), "the goal, on the ground");
        assertVector(0f, 0.15f, 0f, g.rig.position(pose, "foot"), "and the foot, bent onto it");
    }

    @Test
    void aLegNamingABoneTheRigLacksIsAPassThrough() {
        Graph g = new Graph(Rig.ankle(), 0.8f);
        g.ground.height = -0.05f;
        FootPlacementLegDefinition leg = Graph.ankleLeg();
        leg.ikFootBone = BoneName.of("nothing");
        g.footPlacement(Map.of(), leg);
        assertVector(0f, 0.2f, 0f, g.rig.position(g.pose(), "ik_foot"), "untouched");

        Graph noPelvis = new Graph(Rig.ankle(), 0.8f);
        noPelvis.ground.height = -0.05f;
        noPelvis.footPlacement(Map.of("pelvisBone", ""), Graph.ankleLeg());
        assertVector(0f, 0.2f, 0f, noPelvis.rig.position(noPelvis.pose(), "ik_foot"), "no pelvis, no placement");
    }

    @Test
    void aFrameOfFootPlacementAllocatesNothing() {
        com.sun.management.ThreadMXBean threads = threadBean();
        Assumptions.assumeTrue(threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");
        Graph with = new Graph(Rig.ankle(), 0.92f);
        with.ground.height = -0.05f;
        with.footPlacement(Map.of("plantSpeedMode", "Graph", "plantSettings/separatingDistance", 0.05f));
        Graph without = new Graph(Rig.ankle(), 0.92f);
        with.pose();
        without.pose();
        long id = Thread.currentThread().threadId();
        long baseline = measure(threads, id, without);
        long controls = measure(threads, id, with);
        long extra = controls - baseline;
        System.out.printf("[foot placement] %d bytes/1000 frames over a baseline of %d%n", extra, baseline);
        assertTrue(extra < 8_000, "a thousand frames allocated " + extra + " bytes over the baseline");
    }

    private static long measure(com.sun.management.ThreadMXBean threads, long thread, Graph g) {
        for (int i = 0; i < 500; i++) {
            g.frame();
        }
        long before = threads.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 1000; i++) {
            g.frame();
        }
        return threads.getThreadAllocatedBytes(thread) - before;
    }

    private static com.sun.management.ThreadMXBean threadBean() {
        java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        return bean instanceof com.sun.management.ThreadMXBean sun ? sun : null;
    }

    // ------------------------------------------------------------------ fixtures

    /** A flat ground whose height the test moves, standing in for the level. */
    static final class TestGround implements GroundProbe {
        float height;

        @Override
        public boolean sweep(Vector3fc start, Vector3fc direction, float length, float radius, Vector3f hitOut, Vector3f normalOut) {
            float endY = start.y() + direction.y() * length;
            if (height > Math.max(start.y(), endY) || height < Math.min(start.y(), endY)) {
                return false;
            }
            hitOut.set(start.x(), height, start.z());
            normalOut.set(0f, 1f, 0f);
            return true;
        }

        @Override
        public boolean isOnGround() {
            return true;
        }

        @Override
        public boolean floorLocation(Vector3f dest) {
            return false;
        }

        @Override
        public Vector3f floorNormal(Vector3f dest) {
            return dest.set(0f, 1f, 0f);
        }

        @Override
        public Vector3f velocity(Vector3f dest) {
            return dest.set(0f, 0f, 0f);
        }
    }

    /** A rig and the clip that bends its leg. */
    private static final class Rig {
        final Skeleton skeleton;

        private Rig(Skeleton skeleton) {
            this.skeleton = skeleton;
        }

        /** Unreal's shape: hips (0,1,0) → thigh → shin → foot → ball, plus an IK foot bone under the hips. */
        static Rig ankle() {
            Joint[] joints = {new Joint("hips", -1), new Joint("thigh", 0), new Joint("shin", 1),
                    new Joint("foot", 2), new Joint("ball", 3), new Joint("ik_foot", 0)};
            LocalPose bind = new LocalPose(joints.length);
            bind.setTranslation(0, 0f, 1f, 0f);
            bind.setTranslation(2, 0f, -0.5f, 0f);
            bind.setTranslation(3, 0f, -0.5f, 0f);
            bind.setTranslation(4, 0f, 0f, 0.15f);
            bind.setTranslation(5, 0f, -1f, 0f);
            return new Rig(new Skeleton(joints, bind));
        }

        /** hf_man's shape: root (0,1,0) → thigh → shin (a leaf), and a marker under the root at the shin's tail. */
        static Rig marker() {
            Joint[] joints = {new Joint("root", -1), new Joint("thigh", 0), new Joint("shin", 1), new Joint("ik", 0)};
            LocalPose bind = new LocalPose(joints.length);
            bind.setTranslation(0, 0f, 1f, 0f);
            bind.setTranslation(2, 0f, -0.5f, 0f);
            bind.setTranslation(3, 0f, -1f, 0f);
            return new Rig(new Skeleton(joints, bind));
        }

        /**
         * The leg bent about X so the foot hangs straight under the hip at {@code 1 − cos}: the thigh
         * turned by the angle, the shin back by twice it; the IK bone put at the same height.
         */
        Clip bent(float cos, ClipCurve... curves) {
            float angle = (float) Math.acos(cos);
            float half = angle / 2f;
            float sh = (float) Math.sin(half);
            float ch = (float) Math.cos(half);
            float sh2 = (float) Math.sin(-angle);
            float ch2 = (float) Math.cos(-angle);
            String root = skeleton.joint(0).name();
            String ik = skeleton.indexOf("ik_foot") >= 0 ? "ik_foot" : "ik";
            List<Track> tracks = new ArrayList<>();
            tracks.add(track(root, TrackPath.TRANSLATION, 0f, 1f, 0f));
            tracks.add(track("thigh", TrackPath.ROTATION, sh, 0f, 0f, ch));
            tracks.add(track("shin", TrackPath.ROTATION, sh2, 0f, 0f, ch2));
            tracks.add(track(ik, TrackPath.TRANSLATION, 0f, -cos, 0f));
            return new Clip("a", 1f, true, tracks.toArray(new Track[0]), Clip.NO_NOTIFIES, curves, null);
        }

        Vector3f position(ModelPose pose, String bone) {
            return pose.matrix(skeleton.indexOf(bone)).getTranslation(new Vector3f());
        }
    }

    /** {@code Sequence Player(a) → Foot Placement [→ Leg IK] → Output}. */
    private static final class Graph {
        final GB g = new GB(IRGraph.ANIMGRAPH);
        final Rig rig;
        final Clip clip;
        final IRNode out;
        final TestGround ground = new TestGround();
        final Matrix4f rigToWorld = new Matrix4f();
        IRNode last;
        AnimGraphInstance instance;
        private final LocalPose local;
        private final ModelPose model;

        Graph(Rig rig, float cos) {
            this(rig, rig.bent(cos));
        }

        Graph(Rig rig, Clip clip) {
            this.rig = rig;
            this.clip = clip;
            out = g.add(NodeTypeIds.OUTPUT_POSE);
            last = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
            local = new LocalPose(rig.skeleton.jointCount());
            model = new ModelPose(rig.skeleton.jointCount());
        }

        static FootPlacementLegDefinition ankleLeg() {
            FootPlacementLegDefinition leg = new FootPlacementLegDefinition();
            leg.fkFootBone = BoneName.of("foot");
            leg.ikFootBone = BoneName.of("ik_foot");
            leg.ballBone = BoneName.of("ball");
            return leg;
        }

        IRNode footPlacement(Map<String, Object> options) {
            return footPlacement(options, ankleLeg());
        }

        IRNode footPlacement(Map<String, Object> options, FootPlacementLegDefinition... legs) {
            StringBuilder rows = new StringBuilder();
            for (FootPlacementLegDefinition leg : legs) {
                if (!rows.isEmpty()) {
                    rows.append(';');
                }
                rows.append(FootPlacementLegDefinition.write(leg));
            }
            Map<String, Object> all = new java.util.LinkedHashMap<>();
            all.put("pelvisBone", "hips");
            all.putAll(options);
            all.put("legs", rows.toString());
            return control(NodeTypeIds.FOOT_PLACEMENT, all);
        }

        IRNode legIK(LegIKDefinition... legs) {
            StringBuilder rows = new StringBuilder();
            for (LegIKDefinition leg : legs) {
                if (!rows.isEmpty()) {
                    rows.append(';');
                }
                rows.append(LegIKDefinition.write(leg));
            }
            return control(NodeTypeIds.LEG_IK, Map.of("legs", rows.toString()));
        }

        private IRNode control(String type, Map<String, Object> options) {
            IRNode node = g.add(type, options);
            g.wire(last, "pose", node, "source");
            last = node;
            return node;
        }

        FootPlacementNode node() {
            return instance.nodesOf(FootPlacementNode.class).getFirst();
        }

        /** Runs one frame and hands back the model pose. */
        ModelPose pose() {
            frame();
            return model;
        }

        void frame() {
            if (instance == null) {
                g.wire(last, "pose", out, "result");
                CompileResult result = AnimGraphCompiler.compile(g.build());
                assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
                instance = AnimGraphBinding.bind(result.graph(), rig.skeleton, resolver(clip)).newInstance();
                instance.setGroundProbe(ground);
            }
            instance.setRigToWorld(rigToWorld);
            instance.update(DT);
            instance.evaluate(local);
            model.computeFrom(rig.skeleton, local);
        }
    }

    /** A constant track: the same value at 0 and at 1 s. */
    private static Track track(String joint, TrackPath path, float... value) {
        float[] values = new float[value.length * 2];
        System.arraycopy(value, 0, values, 0, value.length);
        System.arraycopy(value, 0, values, value.length, value.length);
        return new Track(joint, path, Interpolation.LINEAR, new float[]{0f, 1f}, values);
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

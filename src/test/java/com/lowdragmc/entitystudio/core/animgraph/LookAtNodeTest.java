package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LookAtNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.LinkedHashMap;
import java.util.Map;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Look At through the compiler, on a head whose +Y is its look axis: root → neck (0,1,0) → head
 * (+0.2) → hat (+0.2), and a target bone off the root. Every test reads where the head's axis
 * ended up pointing, and the hat, which must come along.
 */
class LookAtNodeTest {

    private static final float EPS = 2e-3f;
    private static final float DT = 1f / 60f;
    private static final float R2 = (float) Math.sqrt(0.5);

    @Test
    void theBoneTurnsItsAxisAtThePinAndItsChildComesAlong() {
        Graph g = new Graph();
        g.lookAt(Map.of("pin.lookAtLocation", new float[] {1f, 1.2f, 0f}));
        ModelPose pose = g.pose();
        assertVector(1f, 0f, 0f, g.axis(pose, "head"), "the head's +Y now points +X, at the target");
        assertVector(0.2f, 1.2f, 0f, g.rig.position(pose, "hat"), "the hat followed the head round");
        assertVector(0f, 1.2f, 0f, g.rig.position(pose, "head"), "the head itself did not move");
        assertVector(1f, 0f, 0f, g.node().bound(g.instance).aim(new Vector3f()));
    }

    @Test
    void theClampLimitsHowFarItTurns() {
        Graph g = new Graph();
        g.lookAt(Map.of("pin.lookAtLocation", new float[] {1f, 1.2f, 0f}, "lookAtClamp", 45f));
        assertVector(R2, R2, 0f, g.axis(g.pose(), "head"), "half way to the target, 45° from +Y");

        Graph wide = new Graph();
        wide.lookAt(Map.of("pin.lookAtLocation", new float[] {1f, 1.2f, 0f}, "lookAtClamp", 120f));
        assertVector(1f, 0f, 0f, wide.axis(wide.pose(), "head"), "a clamp wider than the turn changes nothing");
    }

    /**
     * <b>A pinned clamp, wired to a variable, is read per instance</b> — Unreal's
     * {@code LookAtClamp} is {@code PinHiddenByDefault}, and a pin is what it was promoted for.
     *
     * <p>⚠️ Two instances of ONE compiled graph, set differently. The node is shared and only its
     * state is per instance, so a pin written into the node's own settings would give both the last
     * writer's clamp; each has to read its own copy.
     */
    @Test
    void aWiredClampIsReadByEachInstanceFromItsOwnVariable() {
        Rig rig = new Rig();
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Clamp", VarType.FLOAT, 0f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode play = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        // the option says 120 — what the node would use if the wire were ignored
        IRNode look = g.add(
                NodeTypeIds.LOOK_AT,
                opts("bone", "head", "pin.lookAtLocation", new float[] {1f, 1.2f, 0f}, "lookAtClamp", 120f));
        IRNode clamp = g.add(NodeTypeIds.VAR_GET, opts("var", "Clamp"));
        g.wire(play, "pose", look, "source");
        g.wire(clamp, "out", look, "lookAtClamp");
        g.wire(look, "pose", out, "result");
        AnimGraphBinding binding = AnimGraphBinding.bind(compileOk(g.build()), rig.skeleton, resolver(rig.clip(false)));

        AnimGraphInstance tight = binding.newInstance();
        AnimGraphInstance wide = binding.newInstance();
        tight.setFloat(tight.paramIndex("Clamp"), 45f);
        wide.setFloat(wide.paramIndex("Clamp"), 120f);
        // ⚠️ Both updated before either is evaluated: one after the other would pass even with the
        // pin written into the shared settings, because each would read its own write back
        tight.setRigToWorld(new Matrix4f());
        wide.setRigToWorld(new Matrix4f());
        tight.update(DT);
        wide.update(DT);
        Graph reader = new Graph();
        assertVector(R2, R2, 0f, reader.axis(evaluated(rig, tight), "head"), "45° from +Y: this instance's own clamp");
        assertVector(1f, 0f, 0f, reader.axis(evaluated(rig, wide), "head"), "all the way round: the other's");
    }

    private static ModelPose evaluated(Rig rig, AnimGraphInstance instance) {
        LocalPose local = new LocalPose(rig.skeleton.jointCount());
        ModelPose model = new ModelPose(rig.skeleton.jointCount());
        instance.evaluate(local);
        model.computeFrom(rig.skeleton, local);
        return model;
    }

    @Test
    void aTargetBoneIsLookedAtWithThePinAsAnOffsetInItsSpace() {
        Graph g = new Graph();
        g.lookAt(Map.of("lookAtTarget", "target", "pin.lookAtLocation", new float[] {0f, 0f, 0f}));
        assertVector(1f, 0f, 0f, g.axis(g.pose(), "head"), "the target bone sits at (1, 1.2, 0)");

        Graph offset = new Graph();
        offset.lookAt(Map.of("lookAtTarget", "target", "pin.lookAtLocation", new float[] {0f, 1f, 0f}));
        assertVector(R2, R2, 0f, offset.axis(offset.pose(), "head"), "a metre above it: 45° up");
    }

    @Test
    void withoutATargetBoneThePinIsAPointInTheWorld() {
        Graph g = new Graph();
        g.rigToWorld.translation(5f, 0f, 0f);
        g.lookAt(Map.of("pin.lookAtLocation", new float[] {5f, 2.2f, 0f}));
        assertVector(0f, 1f, 0f, g.axis(g.pose(), "head"), "straight above the head in the rig: no turn");
    }

    @Test
    void theLookUpAxisKeepsTheTurnInItsPlane() {
        Graph g = new Graph();
        g.lookAt(Map.of("pin.lookAtLocation", new float[] {1f, 1.2f, 1f}, "useLookUpAxis", true));
        // the target is at 45° between +X and +Z; the look-up axis +X drops the X part
        assertVector(0f, 0f, 1f, g.axis(g.pose(), "head"), "only the part perpendicular to +X");

        Graph free = new Graph();
        free.lookAt(Map.of("pin.lookAtLocation", new float[] {1f, 1.2f, 1f}));
        assertVector(R2, 0f, R2, free.axis(free.pose(), "head"), "without it, straight at the target");
    }

    @Test
    void aZeroAxisFallsBackToTheDefault() {
        Graph g = new Graph();
        g.lookAt(Map.of("pin.lookAtLocation", new float[] {1f, 1.2f, 0f}, "lookAtAxis/axis", new float[] {0f, 0f, 0f}));
        assertVector(1f, 0f, 0f, g.axis(g.pose(), "head"), "+Y, as if nothing had been typed");
    }

    /** The head turned a quarter about Z by the animation, so its own +Y lies along the rig's −X. */
    @Test
    void aTurnedBoneIsStillTurnedInComponentSpace() {
        Graph g = new Graph(true);
        g.lookAt(Map.of("pin.lookAtLocation", new float[] {1f, 1.2f, 1f}));
        assertVector(-1f, 0f, 0f, new Graph(true).axis(new Graph(true).pose(), "head"), "the animation's own turn");
        assertVector(R2, 0f, R2, g.axis(g.pose(), "head"), "the delta is a component-space turn onto the target");
    }

    @Test
    void anAxisFixedInTheRigsSpaceDoesNotTurnWithTheBone() {
        // the look-at axis is the RIG's +X, not the bone's: it already points at the target, so nothing turns —
        // read as the bone's own it would be the turned head's +Y and the head would swing
        Graph g = new Graph(true);
        g.lookAt(Map.of(
                "pin.lookAtLocation",
                new float[] {1f, 1.2f, 0f},
                "lookAtAxis/axis",
                new float[] {1f, 0f, 0f},
                "lookAtAxis/inLocalSpace",
                false));
        assertVector(
                -1f, 0f, 0f, g.axis(g.pose(), "head"), "a fixed axis already on the target: the head keeps its turn");
    }

    @Test
    void theSwingTakesItsTimeAndItsShape() {
        Graph linear = new Graph();
        linear.lookAt(Map.of("pin.lookAtLocation", new float[] {1f, 1.2f, 0f}, "interpolationTime", 0.4f));
        for (int i = 0; i < 6; i++) {
            linear.frame();
        }
        // ⚠️ Unreal's first swing starts from the origin, its initial target: a tenth of a second in, a quarter of the
        // way
        assertVector(
                0.25f,
                0.3f,
                0f,
                linear.node().bound(linear.instance).currentLookAt(new Vector3f()),
                "linear, alpha 0.25");
        for (int i = 0; i < 30; i++) {
            linear.frame();
        }
        assertVector(
                1f,
                1.2f,
                0f,
                linear.node().bound(linear.instance).currentLookAt(new Vector3f()),
                "arrived, and exactly");
        assertVector(1f, 0f, 0f, linear.axis(linear.pose(), "head"));

        Graph sinusoidal = new Graph();
        sinusoidal.lookAt(Map.of(
                "pin.lookAtLocation",
                new float[] {1f, 1.2f, 0f},
                "interpolationTime",
                0.4f,
                "interpolationType",
                "Sinusoidal"));
        for (int i = 0; i < 6; i++) {
            sinusoidal.frame();
        }
        Vector3f eased = sinusoidal.node().bound(sinusoidal.instance).currentLookAt(new Vector3f());
        assertEquals(0.1464f, eased.x, EPS, "sinusoidal at alpha 0.25: (sin(π/4 − π/2) + 1) / 2");

        Graph cubic = new Graph();
        cubic.lookAt(Map.of(
                "pin.lookAtLocation",
                new float[] {1f, 1.2f, 0f},
                "interpolationTime",
                0.4f,
                "interpolationType",
                "EaseInOutExponent2"));
        for (int i = 0; i < 6; i++) {
            cubic.frame();
        }
        assertEquals(
                0.125f,
                cubic.node().bound(cubic.instance).currentLookAt(new Vector3f()).x,
                EPS,
                "ease in-out with exponent 2 at alpha 0.25: (0.5)² / 2");
    }

    @Test
    void aMoveBelowTheTriggerThresholdIsNotANewTarget() {
        Graph g = new Graph();
        g.lookAt(Map.of("pin.lookAtLocation", new float[] {1f, 1.2f, 0f}, "interpolationTriggerThreshold", 0.1f));
        g.pose();
        Vector3f before = g.node().bound(g.instance).currentTarget(new Vector3f());
        assertVector(1f, 1.2f, 0f, before);
        // the rig moves 0.05 in the world: the world point is 0.05 nearer in the rig — below the threshold
        g.rigToWorld.translation(0.05f, 0f, 0f);
        g.pose();
        assertVector(1f, 1.2f, 0f, g.node().bound(g.instance).currentTarget(new Vector3f()), "still the old target");
        g.rigToWorld.translation(0.3f, 0f, 0f);
        g.pose();
        assertVector(0.7f, 1.2f, 0f, g.node().bound(g.instance).currentTarget(new Vector3f()), "a move past it counts");
    }

    @Test
    void aBoneTheRigLacksIsAPassThrough() {
        Graph g = new Graph();
        g.lookAt(Map.of("bone", "nothing", "pin.lookAtLocation", new float[] {1f, 1.2f, 0f}));
        assertVector(0f, 1f, 0f, g.axis(g.pose(), "head"));

        Graph target = new Graph();
        target.lookAt(Map.of("lookAtTarget", "nothing", "pin.lookAtLocation", new float[] {1f, 1.2f, 0f}));
        assertVector(0f, 1f, 0f, target.axis(target.pose(), "head"), "a named target the rig lacks: nothing happens");
    }

    @Test
    void aFrameOfLookAtAllocatesNothing() {
        ThreadMXBean threads = threadBean();
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");
        Graph with = new Graph();
        with.lookAt(Map.of(
                "pin.lookAtLocation",
                new float[] {1f, 1.2f, 0.5f},
                "lookAtClamp",
                30f,
                "useLookUpAxis",
                true,
                "interpolationTime",
                0.5f,
                "interpolationTriggerThreshold",
                0.01f));
        Graph without = new Graph();
        with.pose();
        without.pose();
        long id = Thread.currentThread().threadId();
        long baseline = measure(threads, id, without);
        long controls = measure(threads, id, with);
        long extra = controls - baseline;
        System.out.printf("[look at] %d bytes/1000 frames over a baseline of %d%n", extra, baseline);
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

    /** root → neck (0,1,0) → head (+0.2 y) → hat (+0.2 y), and a target bone under the root at (1, 1.2, 0). */
    private static final class Rig {
        final Skeleton skeleton;

        Rig() {
            Joint[] joints = {
                new Joint("root", -1),
                new Joint("neck", 0),
                new Joint("head", 1),
                new Joint("hat", 2),
                new Joint("target", 0)
            };
            LocalPose bind = new LocalPose(joints.length);
            bind.setTranslation(1, 0f, 1f, 0f);
            bind.setTranslation(2, 0f, 0.2f, 0f);
            bind.setTranslation(3, 0f, 0.2f, 0f);
            bind.setTranslation(4, 1f, 1.2f, 0f);
            skeleton = new Skeleton(joints, bind);
        }

        /** The rig at rest, or with the head turned a quarter about Z (its +Y along the rig's −X). */
        Clip clip(boolean turnedHead) {
            Track[] tracks = turnedHead
                    ? new Track[] {
                        track("root", TrackPath.TRANSLATION, 0f, 0f, 0f),
                        track("head", TrackPath.ROTATION, 0f, 0f, R2, R2)
                    }
                    : new Track[] {track("root", TrackPath.TRANSLATION, 0f, 0f, 0f)};
            return new Clip("a", 1f, true, tracks, Clip.NO_NOTIFIES, null);
        }

        Vector3f position(ModelPose pose, String bone) {
            return pose.matrix(skeleton.indexOf(bone)).getTranslation(new Vector3f());
        }
    }

    /** {@code Sequence Player(a) → Look At → Output}. */
    private static final class Graph {
        final GB g = new GB(IRGraph.ANIMGRAPH);
        final Rig rig = new Rig();
        final IRNode out;
        final Matrix4f rigToWorld = new Matrix4f();
        final boolean turnedHead;
        IRNode last;
        AnimGraphInstance instance;
        private final LocalPose local;
        private final ModelPose model;

        Graph() {
            this(false);
        }

        Graph(boolean turnedHead) {
            this.turnedHead = turnedHead;
            out = g.add(NodeTypeIds.OUTPUT_POSE);
            last = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
            local = new LocalPose(rig.skeleton.jointCount());
            model = new ModelPose(rig.skeleton.jointCount());
        }

        IRNode lookAt(Map<String, Object> options) {
            Map<String, Object> all = new LinkedHashMap<>();
            all.put("bone", "head");
            all.putAll(options);
            IRNode node = g.add(NodeTypeIds.LOOK_AT, all);
            g.wire(last, "pose", node, "source");
            last = node;
            return node;
        }

        LookAtNode node() {
            return instance.nodesOf(LookAtNode.class).getFirst();
        }

        /** The bone's +Y in component space, unit. */
        Vector3f axis(ModelPose pose, String bone) {
            return pose.matrix(rig.skeleton.indexOf(bone))
                    .transformDirection(new Vector3f(0f, 1f, 0f))
                    .normalize();
        }

        ModelPose pose() {
            frame();
            return model;
        }

        void frame() {
            if (instance == null) {
                g.wire(last, "pose", out, "result");
                CompileResult result = AnimGraphCompiler.compile(g.build());
                assertTrue(
                        result.success(),
                        () -> "compile failed: " + result.report().messages());
                instance = AnimGraphBinding.bind(result.graph(), rig.skeleton, resolver(rig.clip(turnedHead)))
                        .newInstance();
            }
            instance.setRigToWorld(rigToWorld);
            instance.update(DT);
            instance.evaluate(local);
            model.computeFrom(rig.skeleton, local);
        }
    }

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

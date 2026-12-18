package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.CurveNameRow;
import com.lowdragmc.entitystudio.core.animgraph.control.WarpBoneRow;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.DeadBlendingNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.InertializationNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.InertializationRequest;
import com.lowdragmc.entitystudio.core.animgraph.nodes.InertializationRequester;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

/**
 * The Inertialization and Dead Blending nodes on their own (design doc 92 §3, §3.9), asked directly for a blend the
 * way a layer switch asks them. The rig is {@code a / b → Blend (alpha) → node → Output}: flipping alpha is the jump,
 * the request is what a switch would have sent with it.
 *
 * <p>Expected numbers are worked out from Unreal's formulas here, not read back from the node: with no velocity the
 * inertialization offset is {@code x0 · (1 − 10τ³ + 15τ⁴ − 6τ⁵)}, which at τ = ¼, ½, ¾ is 0.896484375, 0.5 and
 * 0.103515625 of the jump; the velocity case and Dead Blending have a small oracle of their own below.
 */
class InertialBlendNodesTest {

    private static final int ROOT = 0;
    private static final int SPINE = 1;
    private static final int ARM = 2;
    private static final float EPS = 1e-4f;

    // ================================================================== rig

    private static final class Rig {
        final AnimGraphInstance inst;
        final AnimNode node;
        final int pick;

        Rig(AnimGraphInstance inst, AnimNode node) {
            this.inst = inst;
            this.node = node;
            this.pick = inst.paramIndex("pick");
        }

        LocalPose frame(float dt) {
            inst.update(dt);
            LocalPose pose = new LocalPose(inst.binding().skeleton().jointCount());
            inst.evaluate(pose);
            return pose;
        }

        /** The jump and its request together, as a switch makes them. */
        void switchTo(float pickB, float duration) {
            inst.setFloat(pick, pickB);
            request(new InertializationRequest(duration, null, null));
        }

        void request(InertializationRequest request) {
            ((InertializationRequester) node).requestInertialization(inst, request);
        }

        boolean blending() {
            return node instanceof InertializationNode in
                    ? in.isBlending(inst)
                    : ((DeadBlendingNode) node).isBlending(inst);
        }

        float duration() {
            return node instanceof InertializationNode in
                    ? in.duration(inst)
                    : ((DeadBlendingNode) node).duration(inst);
        }
    }

    /** {@code a / b → Blend(pick) → [typeId] → Output}; {@code typeId} null for no node at all. */
    private static IRGraph graph(String typeId, Map<String, Object> nodeOptions, IRNode[] nodeOut) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode pick = g.add(NodeTypeIds.VAR_GET, opts("var", "pick"));
        g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a")), "pose", blend, "a");
        g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "b")), "pose", blend, "b");
        g.wire(pick, "out", blend, "alpha");
        g.var("pick", VarType.FLOAT, 0f);
        if (typeId == null) {
            g.wire(blend, "pose", out, "result");
        } else {
            IRNode node = g.add(typeId, nodeOptions);
            g.wire(blend, "pose", node, "source");
            g.wire(node, "pose", out, "result");
            nodeOut[0] = node;
        }
        return g.build();
    }

    private static Rig rig(String typeId, Map<String, Object> options, Skeleton skeleton, Clip a, Clip b) {
        IRNode[] node = new IRNode[1];
        CompiledAnimGraph graph = compileOk(graph(typeId, options, node));
        AnimGraphInstance inst =
                AnimGraphBinding.bind(graph, skeleton, resolver(a, b)).newInstance();
        AnimNode compiled =
                node[0] == null ? null : graph.debugNodes(node[0].id()).getFirst();
        return new Rig(inst, compiled);
    }

    private static Rig rig(String typeId, Map<String, Object> options, Clip a, Clip b) {
        return rig(typeId, options, skeleton3(), a, b);
    }

    private static Rig inertialization(Clip a, Clip b) {
        return rig(NodeTypeIds.INERTIALIZATION, Map.of(), a, b);
    }

    private static Rig deadBlending(Map<String, Object> options, Clip a, Clip b) {
        return rig(NodeTypeIds.DEAD_BLENDING, options, a, b);
    }

    // ================================================================== clips

    /** Every joint's translation x held at {@code x}, and the named curves held at their values. */
    private static Clip held(String name, float x, Object... curves) {
        Track[] tracks = {linearXTrack("root", x, x, 1f), linearXTrack("spine", x, x, 1f), linearXTrack("arm", x, x, 1f)
        };
        List<ClipCurve> list = new ArrayList<>();
        for (int i = 0; i < curves.length; i += 2) {
            float v = (Float) curves[i + 1];
            list.add(new ClipCurve((String) curves[i], Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {v, v}));
        }
        return new Clip(name, 1f, true, tracks, Clip.NO_NOTIFIES, list.toArray(new ClipCurve[0]), null);
    }

    /** The root's translation x going from {@code from} to {@code to} over one second, the curve {@code C} likewise. */
    private static Clip ramp(String name, float from, float to) {
        ClipCurve c = new ClipCurve("C", Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {from, to});
        return new Clip(
                name,
                1f,
                true,
                new Track[] {linearXTrack("root", from, to, 1f)},
                Clip.NO_NOTIFIES,
                new ClipCurve[] {c},
                null);
    }

    /** The root's scale going from {@code from} to {@code to} over {@code seconds}, then held. */
    private static Clip scaling(String name, float from, float to, float seconds) {
        Track scale =
                new Track("root", TrackPath.SCALE, Interpolation.LINEAR, new float[] {0f, seconds, 1f}, new float[] {
                    from, from, from, to, to, to, to, to, to
                });
        return new Clip(name, 1f, false, new Track[] {scale}, Clip.NO_NOTIFIES, null);
    }

    /** The root turning about Y from 0° to {@code degrees} over one second. */
    private static Clip turning(String name, float degrees) {
        Quaternionf end = new Quaternionf().rotationY((float) Math.toRadians(degrees));
        Track turn = new Track("root", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 0f, 0f, 1f, end.x, end.y, end.z, end.w
        });
        return new Clip(name, 1f, false, new Track[] {turn}, Clip.NO_NOTIFIES, null);
    }

    private static float yawDegrees(LocalPose pose, int joint) {
        Quaternionf q = new Quaternionf(pose.rx(joint), pose.ry(joint), pose.rz(joint), pose.rw(joint));
        return (float) Math.toDegrees(2 * Math.atan2(q.y, q.w));
    }

    private static Skeleton riggedWith(BlendProfile... profiles) {
        Map<String, BlendProfile> byName = new LinkedHashMap<>();
        for (BlendProfile profile : profiles) {
            byName.put(profile.name(), profile);
        }
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)};
        return new Skeleton(joints, new LocalPose(3), byName);
    }

    private static String bones(String... names) {
        StringBuilder packed = new StringBuilder();
        for (String name : names) {
            WarpBoneRow row = new WarpBoneRow();
            row.bone = BoneName.of(name);
            packed.append(packed.isEmpty() ? "" : ";").append(WarpBoneRow.write(row));
        }
        return packed.toString();
    }

    private static String curves(String... names) {
        StringBuilder packed = new StringBuilder();
        for (String name : names) {
            CurveNameRow row = new CurveNameRow();
            row.curve = name;
            packed.append(packed.isEmpty() ? "" : ";").append(CurveNameRow.write(row));
        }
        return packed.toString();
    }

    // ================================================================== oracles, from Unreal's source

    /** {@code CalcInertialFloat} ({@code AnimNode_Inertialization.cpp:109–224}) for x0 ≥ 0, in doubles. */
    private static double quintic(double x0, double v0, double t, double t1) {
        if (v0 > 0) {
            v0 = 0;
        }
        if (v0 < -1e-4) {
            t1 = Math.min(t1, -5 * x0 / v0);
        }
        if (t >= t1) {
            return 0;
        }
        double a0 = Math.max(0, (-8 * t1 * v0 - 20 * x0) / (t1 * t1));
        double a = -0.5 * (a0 * t1 * t1 + 6 * t1 * v0 + 12 * x0) / Math.pow(t1, 5);
        double b = 0.5 * (3 * a0 * t1 * t1 + 16 * t1 * v0 + 30 * x0) / Math.pow(t1, 4);
        double c = -0.5 * (3 * a0 * t1 * t1 + 12 * t1 * v0 + 20 * x0) / Math.pow(t1, 3);
        return a * Math.pow(t, 5) + b * Math.pow(t, 4) + c * Math.pow(t, 3) + 0.5 * a0 * t * t + v0 * t + x0;
    }

    /** {@code FMath::InvExpApprox}. */
    private static double invExp(double x) {
        return 1 / (1 + 1.00746054 * x + 0.45053901 * x * x + 0.25724632 * x * x * x);
    }

    /** One component of Dead Blending's {@code InitFrom} + {@code ApplyTo} with the default Hermite blend. */
    private static double deadBlend(
            double prev, double curr, double dest, double dt, double t, double duration, double maxVelocity) {
        double v = Math.max(-maxVelocity, Math.min(maxVelocity, (curr - prev) / dt));
        double clipped = v >= 0 && v < 1e-4 ? 1e-4 : v < 0 && v > -1e-4 ? -1e-4 : v;
        double halfLife = Math.max(0.05, Math.min(1.0, 1.0 * ((dest - curr) / clipped)));
        double c = 0.69314718056 / halfLife;
        double extrapolated = v * v > 1e-8 ? curr + v / c * (1 - invExp(c * t)) : curr;
        double a = Math.min(1, t / duration);
        double alpha = 1 - a * a * (3 - 2 * a);
        return dest + (extrapolated - dest) * alpha;
    }

    // ================================================================== inertialization

    @Test
    void withoutARequestThePoseIsTheInputBitForBit() {
        Clip a = ramp("a", 0f, 10f);
        Clip b = turning("b", 90f);
        Rig with = inertialization(a, b);
        Rig without = rig(null, Map.of(), a, b);
        for (int frame = 0; frame < 12; frame++) {
            float pick = frame < 6 ? 0f : 0.5f;
            with.inst.setFloat(with.pick, pick);
            without.inst.setFloat(without.pick, pick);
            LocalPose p = with.frame(0.05f);
            LocalPose q = without.frame(0.05f);
            for (int j = 0; j < 3; j++) {
                float[] mine = {p.tx(j), p.ty(j), p.tz(j), p.rx(j), p.ry(j), p.rz(j), p.rw(j), p.sx(j), p.sy(j), p.sz(j)
                };
                float[] theirs = {
                    q.tx(j), q.ty(j), q.tz(j), q.rx(j), q.ry(j), q.rz(j), q.rw(j), q.sx(j), q.sy(j), q.sz(j)
                };
                for (int k = 0; k < mine.length; k++) {
                    assertEquals(
                            Float.floatToRawIntBits(theirs[k]),
                            Float.floatToRawIntBits(mine[k]),
                            "frame " + frame + " joint " + j + " component " + k);
                }
            }
            assertEquals(
                    Float.floatToRawIntBits(without.inst.curveValue("C")),
                    Float.floatToRawIntBits(with.inst.curveValue("C")));
        }
        assertFalse(with.blending());
    }

    @Test
    void aSwitchStartsFromTheOldPoseAndDiesAwayOnTheQuintic() {
        Rig rig = inertialization(held("a", 0f), held("b", 10f));
        rig.frame(0.05f);
        rig.frame(0.05f);
        rig.switchTo(1f, 0.2f);
        // the first frame of the blend is already dt into it, as in Unreal
        assertEquals(10f - 10f * 0.896484375f, rig.frame(0.05f).tx(ROOT), EPS);
        assertEquals(5f, rig.frame(0.05f).tx(ROOT), EPS);
        assertEquals(10f - 10f * 0.103515625f, rig.frame(0.05f).tx(ROOT), EPS);
        LocalPose end = rig.frame(0.05f);
        assertEquals(10f, end.tx(ROOT), 0f, "the new pose exactly, once the time is up");
        assertFalse(rig.blending());
    }

    @Test
    void theOldPosesVelocityCarriesIntoTheBlend() {
        // a walks at 10/s towards b's 10; switched at 2, the blend leaves at that speed instead of stopping dead
        Rig rig = inertialization(ramp("a", 0f, 10f), held("b", 10f));
        rig.frame(0.1f);
        assertEquals(2f, rig.frame(0.1f).tx(ROOT), 1e-3f);
        rig.switchTo(1f, 1f);
        float first = rig.frame(0.1f).tx(ROOT);
        assertEquals(10f - (float) quintic(8, -10, 0.1, 1), first, 1e-3f);
        assertEquals(3.01618f, first, 1e-3f, "x0 = 8, v0 = −10: −18t⁵ + 40t⁴ − 20t³ − 10t + 8 at t = 0.1");
        assertEquals(10f, (first - 2f) / 0.1f, 0.5f, "about the speed it had");
    }

    @Test
    void anInterruptionTakesTheTimeItLostOffTheNextOne() {
        // Unreal's deficit: the second interruption in a row is shortened by what the first one had left
        Rig rig = inertialization(held("a", 0f), held("b", 10f));
        rig.frame(0.1f);
        rig.frame(0.1f);
        rig.switchTo(1f, 0.4f);
        rig.frame(0.1f);
        assertEquals(0.4f, rig.duration(), EPS);
        rig.switchTo(0f, 0.4f);
        rig.frame(0.1f);
        assertEquals(0.4f, rig.duration(), EPS, "no deficit carried yet: this one runs whole");
        rig.switchTo(1f, 0.4f);
        rig.frame(0.05f); // short of the 0.1 it gets, or it would be over by the end of the frame
        assertEquals(0.1f, rig.duration(), EPS, "0.4 less the 0.3 the last one had left");
    }

    @Test
    void theDefaultProfileGivesEachBoneItsOwnTime() {
        BlendProfile fastArm = new BlendProfile(
                "fastArm", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("arm", 0.5f, true)));
        Rig rig = rig(
                NodeTypeIds.INERTIALIZATION,
                opts("defaultBlendProfile", "fastArm"),
                riggedWith(fastArm),
                held("a", 0f),
                held("b", 10f));
        rig.frame(0.05f);
        rig.frame(0.05f);
        rig.switchTo(1f, 0.2f);
        LocalPose pose = rig.frame(0.05f);
        assertEquals(10f - 10f * 0.896484375f, pose.tx(SPINE), EPS, "unlisted: the whole 0.2 s");
        assertEquals(5f, pose.tx(ARM), EPS, "time factor 0.5: halfway through its 0.1 s");
        pose = rig.frame(0.05f);
        assertEquals(10f, pose.tx(ARM), 0f);
        assertEquals(5f, pose.tx(SPINE), EPS);
    }

    @Test
    void aRequestsOwnProfileWinsOverTheDefault() {
        BlendProfile fastArm = new BlendProfile(
                "fastArm", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("arm", 0.5f, true)));
        Rig rig = rig(
                NodeTypeIds.INERTIALIZATION,
                opts("defaultBlendProfile", "fastArm"),
                riggedWith(fastArm),
                held("a", 0f),
                held("b", 10f));
        rig.frame(0.05f);
        rig.frame(0.05f);
        rig.inst.setFloat(rig.pick, 1f);
        // the spine at a time factor of 0.25, the arm left whole
        rig.request(new InertializationRequest(0.2f, new float[] {1f, 0.25f, 1f}, BlendProfileMode.TIME_FACTOR));
        LocalPose pose = rig.frame(0.05f);
        assertEquals(10f, pose.tx(SPINE), 0f, "its 0.05 s are up");
        assertEquals(10f - 10f * 0.896484375f, pose.tx(ARM), EPS, "the default's 0.5 is not applied");
    }

    @Test
    void aLaterRequestWithoutAProfileIsItsTimeOnEveryBone() {
        // Unreal's merge: the first request falls back to the node's default profile, a later one does not
        BlendProfile slowSpine = new BlendProfile(
                "slowSpine", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("spine", 2f, false)));
        Rig rig = rig(
                NodeTypeIds.INERTIALIZATION,
                opts("defaultBlendProfile", "slowSpine"),
                riggedWith(slowSpine),
                held("a", 0f),
                held("b", 10f));
        rig.frame(0.05f);
        rig.frame(0.05f);
        rig.inst.setFloat(rig.pick, 1f);
        rig.request(new InertializationRequest(0.2f, null, null)); // spine 0.4, the rest 0.2
        rig.request(new InertializationRequest(0.3f, null, null)); // 0.3 everywhere: the minimum is 0.3 on the spine
        LocalPose pose = rig.frame(0.15f);
        assertEquals(10f - 10f * 0.5f, pose.tx(SPINE), EPS, "0.15 of the spine's 0.3");
        assertEquals(10f - 10f * 0.103515625f, pose.tx(ROOT), EPS, "0.15 of the root's 0.2");
    }

    @Test
    void theProfileModesTurnOneTimeIntoTimesPerBone() {
        float[] out = new float[3];
        InertializationRequest.fillDurations(0.4f, new float[] {1f, 0.5f, 2f}, BlendProfileMode.TIME_FACTOR, out);
        assertArrayEquals(new float[] {0.4f, 0.2f, 0.8f}, out, EPS);
        InertializationRequest.fillDurations(0.4f, new float[] {1f, 0.5f, 0f}, BlendProfileMode.WEIGHT_FACTOR, out);
        assertArrayEquals(new float[] {0.4f, 0.8f, 0.4f}, out, EPS, "a weight of about 0 leaves the bone whole");
        InertializationRequest.fillDurations(0.4f, new float[] {1f, 0.5f, 0f}, BlendProfileMode.BLEND_MASK, out);
        assertArrayEquals(new float[] {0.4f, 0.4f, 0.4f}, out, EPS, "a mask is not a timing table");
    }

    @Test
    void filteredBonesAndCurvesJumpStraightToTheNewPose() {
        Rig rig = rig(
                NodeTypeIds.INERTIALIZATION,
                opts("filteredBones", bones("arm"), "filteredCurves", curves("F")),
                held("a", 0f, "C", 0f, "F", 0f),
                held("b", 10f, "C", 10f, "F", 10f));
        rig.frame(0.05f);
        rig.frame(0.05f);
        rig.switchTo(1f, 0.2f);
        LocalPose pose = rig.frame(0.05f);
        assertEquals(10f, pose.tx(ARM), 0f);
        assertEquals(10f - 10f * 0.896484375f, pose.tx(SPINE), EPS);
        assertEquals(10f, rig.inst.curveValue("F"), 0f);
        assertEquals(10f - 10f * 0.896484375f, rig.inst.curveValue("C"), EPS, "a curve fades like a bone");
    }

    @Test
    void aRequestBeforeAnyPoseWasSeenIsDropped() {
        Rig rig = inertialization(held("a", 0f), held("b", 10f));
        rig.switchTo(1f, 0.2f);
        assertEquals(10f, rig.frame(0.05f).tx(ROOT), 0f, "nothing to blend from");
        assertFalse(rig.blending());
    }

    /** {@code [a / b → Blend(pick) → node] / hidden → Blend(hide) → Output}: the node is skipped while hidden. */
    private static Rig hideable(String typeId, Map<String, Object> options) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode pickBlend = g.add(NodeTypeIds.BLEND);
        g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a")), "pose", pickBlend, "a");
        g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "b")), "pose", pickBlend, "b");
        g.wire(g.add(NodeTypeIds.VAR_GET, opts("var", "pick")), "out", pickBlend, "alpha");
        IRNode node = g.add(typeId, options);
        g.wire(pickBlend, "pose", node, "source");
        IRNode hideBlend = g.add(NodeTypeIds.BLEND);
        g.wire(node, "pose", hideBlend, "a");
        g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "hidden")), "pose", hideBlend, "b");
        g.wire(g.add(NodeTypeIds.VAR_GET, opts("var", "hide")), "out", hideBlend, "alpha");
        g.wire(hideBlend, "pose", out, "result");
        g.var("pick", VarType.FLOAT, 0f);
        g.var("hide", VarType.FLOAT, 0f);
        CompiledAnimGraph graph = compileOk(g.build());
        AnimGraphInstance inst = AnimGraphBinding.bind(
                        graph, skeleton3(), resolver(held("a", 0f), held("b", 10f), held("hidden", -5f)))
                .newInstance();
        return new Rig(inst, graph.debugNodes(node.id()).getFirst());
    }

    @Test
    void aNodeThatMissedUpdatesDoesNotBlendFromWhatItSawBefore() {
        Rig rig = hideable(NodeTypeIds.INERTIALIZATION, Map.of());
        int hide = rig.inst.paramIndex("hide");
        rig.frame(0.05f);
        rig.frame(0.05f); // it has seen a's 0
        rig.inst.setFloat(hide, 1f);
        rig.frame(0.05f); // skipped
        rig.inst.setFloat(hide, 0f);
        rig.switchTo(1f, 0.2f); // asked on the frame it comes back
        assertEquals(10f, rig.frame(0.05f).tx(ROOT), 0f, "a pose from before the gap is not blended from");
        assertFalse(rig.blending());
    }

    @Test
    void resetOnBecomingRelevantStopsABlendThatWasUnderWay() {
        for (boolean reset : new boolean[] {false, true}) {
            Rig rig = hideable(NodeTypeIds.INERTIALIZATION, opts("resetOnBecomingRelevant", reset));
            int hide = rig.inst.paramIndex("hide");
            rig.frame(0.05f);
            rig.frame(0.05f);
            rig.switchTo(1f, 1f);
            rig.frame(0.05f);
            assertTrue(rig.blending());
            rig.inst.setFloat(hide, 1f);
            rig.frame(0.05f);
            rig.inst.setFloat(hide, 0f);
            LocalPose back = rig.frame(0.05f);
            assertEquals(!reset, rig.blending(), "reset " + reset);
            if (reset) {
                assertEquals(10f, back.tx(ROOT), 0f);
            } else {
                assertTrue(back.tx(ROOT) < 10f, "still fading in: " + back.tx(ROOT));
            }
        }
    }

    // ================================================================== dead blending

    private static Map<String, Object> fastEnough(Object... more) {
        Map<String, Object> options = new LinkedHashMap<>(opts("maximumTranslationVelocity", 100f));
        options.putAll(opts(more));
        return options;
    }

    @Test
    void deadBlendingWithoutARequestIsTheInputBitForBit() {
        Clip a = ramp("a", 0f, 10f);
        Clip b = turning("b", 90f);
        Rig with = deadBlending(Map.of(), a, b);
        Rig without = rig(null, Map.of(), a, b);
        for (int frame = 0; frame < 12; frame++) {
            float pick = frame < 6 ? 0f : 0.5f;
            with.inst.setFloat(with.pick, pick);
            without.inst.setFloat(without.pick, pick);
            LocalPose p = with.frame(0.05f);
            LocalPose q = without.frame(0.05f);
            for (int j = 0; j < 3; j++) {
                assertEquals(Float.floatToRawIntBits(q.tx(j)), Float.floatToRawIntBits(p.tx(j)));
                assertEquals(Float.floatToRawIntBits(q.ry(j)), Float.floatToRawIntBits(p.ry(j)));
                assertEquals(Float.floatToRawIntBits(q.rw(j)), Float.floatToRawIntBits(p.rw(j)));
            }
            assertEquals(
                    Float.floatToRawIntBits(without.inst.curveValue("C")),
                    Float.floatToRawIntBits(with.inst.curveValue("C")));
        }
    }

    @Test
    void theOldPoseRunsOnWhileItFadesOut() {
        // a walks at 10/s towards b's 10: half-life 1 × 8/10 = 0.8 s
        Rig rig = deadBlending(fastEnough(), ramp("a", 0f, 10f), held("b", 10f));
        rig.frame(0.1f);
        rig.frame(0.1f);
        rig.switchTo(1f, 0.5f);
        for (int frame = 1; frame <= 4; frame++) {
            double t = 0.1 * frame;
            float x = rig.frame(0.1f).tx(ROOT);
            assertEquals((float) deadBlend(1, 2, 10, 0.1, t, 0.5, 100), x, 1e-3f, "t " + t);
        }
        assertEquals(10f, rig.frame(0.1f).tx(ROOT), 0f);
        assertFalse(rig.blending());
    }

    @Test
    void motionAwayFromTheNewPoseStopsAtTheShortestHalfLife() {
        Rig rig = deadBlending(fastEnough(), ramp("a", 0f, 10f), held("b", -10f));
        rig.frame(0.1f);
        rig.frame(0.1f);
        rig.switchTo(1f, 0.5f);
        float x = rig.frame(0.1f).tx(ROOT);
        assertEquals((float) deadBlend(1, 2, -10, 0.1, 0.1, 0.5, 100), x, 1e-3f);
    }

    @Test
    void theCarriedVelocityIsCappedAtTheMaximum() {
        // the default cap, 5 blocks/s, under a's 10
        Rig rig = deadBlending(Map.of(), ramp("a", 0f, 10f), held("b", 10f));
        rig.frame(0.1f);
        rig.frame(0.1f);
        rig.switchTo(1f, 0.5f);
        float x = rig.frame(0.1f).tx(ROOT);
        assertEquals((float) deadBlend(1, 2, 10, 0.1, 0.1, 0.5, 5), x, 1e-3f);
        assertNotEquals((float) deadBlend(1, 2, 10, 0.1, 0.1, 0.5, 100), x, 1e-2f);
    }

    @Test
    void theShortestRequestIsTheOneTaken() {
        Rig rig = deadBlending(Map.of(), held("a", 0f), held("b", 10f));
        rig.frame(0.1f);
        rig.inst.setFloat(rig.pick, 1f);
        rig.request(new InertializationRequest(0.5f, null, null));
        rig.request(new InertializationRequest(0.3f, null, null));
        rig.frame(0.1f);
        assertEquals(0.3f, rig.duration(), EPS);
    }

    @Test
    void theMultiplierAndTheDefaultSettingsDecideTheTime() {
        Rig scaled = deadBlending(opts("blendTimeMultiplier", 2f), held("a", 0f), held("b", 10f));
        scaled.frame(0.1f);
        scaled.switchTo(1f, 0.3f);
        scaled.frame(0.1f);
        assertEquals(0.6f, scaled.duration(), EPS);

        Rig fixed = deadBlending(
                opts("alwaysUseDefaultBlendSettings", true, "defaultBlendDuration", 0.2f, "blendTimeMultiplier", 2f),
                held("a", 0f),
                held("b", 10f));
        fixed.frame(0.1f);
        fixed.switchTo(1f, 1.5f);
        fixed.frame(0.1f);
        assertEquals(0.4f, fixed.duration(), EPS, "the default 0.2, still multiplied, whatever was asked");
    }

    @Test
    void curvesRunOnFromTheOldValueOrFadeInFromZero() {
        // C is carried on, E is not extrapolated (fades in from 0), F jumps, G is new in b (fades in from 0)
        Rig rig = deadBlending(
                opts("filteredCurves", curves("F"), "extrapolationFilteredCurves", curves("E")),
                held("a", 0f, "C", 4f, "E", 4f, "F", 4f),
                held("b", 0f, "C", 10f, "E", 10f, "F", 10f, "G", 10f));
        rig.frame(0.1f);
        rig.frame(0.1f);
        rig.switchTo(1f, 0.5f);
        rig.frame(0.1f);
        float alpha = 1f - (0.2f * 0.2f * (3f - 2f * 0.2f));
        assertEquals(10f + (4f - 10f) * alpha, rig.inst.curveValue("C"), 1e-3f);
        assertEquals(10f + (0f - 10f) * alpha, rig.inst.curveValue("E"), 1e-3f);
        assertEquals(10f, rig.inst.curveValue("F"), 0f);
        assertEquals(10f + (0f - 10f) * alpha, rig.inst.curveValue("G"), 1e-3f);
    }

    @Test
    void aTurningBoneKeepsTurningTheWayItWasGoing() {
        // a turns at 90°/s, b is turned 90°: after the switch the root is past where a left it, short of b
        Rig rig = deadBlending(Map.of(), turning("a", 90f), turnedBy("b", 90f));
        float first = yawDegrees(rig.frame(0.1f), ROOT);
        float before = yawDegrees(rig.frame(0.1f), ROOT);
        assertEquals(18f, before, 1.5f, "a linear rotation track is a normalized lerp, a little short of 18°");
        rig.switchTo(1f, 0.5f);
        float after = yawDegrees(rig.frame(0.1f), ROOT);
        // about one axis the rotation vector is the angle, so the one-component oracle holds in degrees
        assertEquals((float) deadBlend(first, before, 90, 0.1, 0.1, 0.5, 360), after, 0.05f);
        float withoutVelocity = before + (90f - before) * (0.2f * 0.2f * (3f - 2f * 0.2f));
        assertTrue(after > withoutVelocity + 5f, "carried on past a plain cross-fade's " + withoutVelocity);
    }

    private static Clip turnedBy(String name, float degrees) {
        Quaternionf q = new Quaternionf().rotationY((float) Math.toRadians(degrees));
        Track turn = new Track("root", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            q.x, q.y, q.z, q.w, q.x, q.y, q.z, q.w
        });
        return new Clip(name, 1f, true, new Track[] {turn}, Clip.NO_NOTIFIES, null);
    }

    @Test
    void scalesBlendByMultiplyingUnlessToldToAdd() {
        // a shrinks fast to 0.1, b is 0.05: carried on by adding, the scale overshoots below zero
        Rig byRatio = deadBlending(Map.of(), scaling("a", 1f, 0.1f, 0.2f), scaling("b", 0.05f, 0.05f, 0.2f));
        Rig byAdding = deadBlending(
                opts("linearlyInterpolateScales", true),
                scaling("a", 1f, 0.1f, 0.2f),
                scaling("b", 0.05f, 0.05f, 0.2f));
        for (Rig rig : new Rig[] {byRatio, byAdding}) {
            rig.frame(0.1f);
            rig.frame(0.1f);
            rig.switchTo(1f, 0.5f);
        }
        float ratio = byRatio.frame(0.1f).sx(ROOT);
        float added = byAdding.frame(0.1f).sx(ROOT);
        assertTrue(ratio > 0f, "multiplying never crosses zero: " + ratio);
        assertTrue(added < 0f, "adding does, as it does in Unreal: " + added);
    }

    @Test
    void deadBlendingDropsABlendWhenItComesBackByDefault() {
        Rig rig = hideable(NodeTypeIds.DEAD_BLENDING, Map.of());
        int hide = rig.inst.paramIndex("hide");
        rig.frame(0.05f);
        rig.frame(0.05f);
        rig.switchTo(1f, 1f);
        rig.frame(0.05f);
        assertTrue(rig.blending());
        rig.inst.setFloat(hide, 1f);
        rig.frame(0.05f);
        rig.inst.setFloat(hide, 0f);
        assertEquals(10f, rig.frame(0.05f).tx(ROOT), 0f);
        assertFalse(rig.blending());
    }

    // ================================================================== compiling

    @Test
    void bothNodesCompileFromBareOptionsAndWarnOnlyWhenTheyShould() {
        IRNode[] node = new IRNode[1];
        CompileResult bare = AnimGraphCompiler.compile(graph(NodeTypeIds.DEAD_BLENDING, Map.of(), node));
        assertTrue(bare.success());
        assertTrue(bare.report().messages().isEmpty(), () -> "" + bare.report().messages());
        CompileResult custom =
                AnimGraphCompiler.compile(graph(NodeTypeIds.DEAD_BLENDING, opts("defaultBlendMode", "CUSTOM"), node));
        assertTrue(custom.success());
        assertFalse(custom.report().messages().isEmpty(), "Custom with no curve says so");
        CompileResult inertialization = AnimGraphCompiler.compile(graph(NodeTypeIds.INERTIALIZATION, Map.of(), node));
        assertTrue(inertialization.success());
        assertTrue(inertialization.report().messages().isEmpty());
        CompileResult unwired = AnimGraphCompiler.compile(unwiredSource());
        assertTrue(unwired.success());
        assertTrue(
                unwired.report().messages().stream().anyMatch(m -> m.text().contains("'source' is not connected")),
                "a source pin left empty is warned about and stands in the bind pose, as on every pose node");
    }

    private static IRGraph unwiredSource() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode node = g.add(NodeTypeIds.INERTIALIZATION);
        g.wire(node, "pose", out, "result");
        return g.build();
    }
}

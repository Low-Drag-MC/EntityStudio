package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.util.List;
import org.junit.jupiter.api.Test;

/** v1b batch 1: Blend Poses by Bool/Int (timed fades, reset-on-activation) and pose caches. */
public class BlendAndCacheTest {

    private static final int SPINE = 1;
    private static final float EPS = 1e-3f;

    private static AnimGraphInstance instance(IRGraph ir, Clip... clips) {
        return AnimGraphBinding.bind(compileOk(ir), skeleton3(), resolver(clips))
                .newInstance();
    }

    private static float spineX(AnimGraphInstance inst) {
        LocalPose pose = new LocalPose(3);
        inst.evaluate(pose);
        return pose.tx(SPINE);
    }

    // ---- Blend Poses by Bool

    private static IRGraph blendBoolGraph(float blendTime, boolean reset, String trueClip, String falseClip) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(
                NodeTypeIds.BLEND_BOOL,
                opts(
                        "trueBlendTime",
                        blendTime,
                        "falseBlendTime",
                        blendTime,
                        "childUpdateMode",
                        reset ? "ResetChildOnActivate" : "Default"));
        IRNode t = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", trueClip));
        IRNode f = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", falseClip));
        IRNode get = g.add(NodeTypeIds.VAR_GET, opts("var", "on"));
        g.wire(t, "pose", blend, "true");
        g.wire(f, "pose", blend, "false");
        g.wire(get, "out", blend, "active");
        g.wire(blend, "pose", out, "result");
        g.var("on", VarType.BOOL, 0f);
        return g.build();
    }

    /** Halfway is 0.5 on the default blend type too: Hermite Cubic is symmetric about the middle. */
    @Test
    void blendBoolFadesBetweenSides() {
        AnimGraphInstance inst = instance(
                blendBoolGraph(0.2f, false, "high", "low"),
                constX("high", "spine", 10f, 1f, true),
                constX("low", "spine", 0f, 1f, true));
        inst.update(0f);
        assertEquals(0f, spineX(inst), EPS); // first frame snaps to the inactive side

        inst.setBool(inst.paramIndex("on"), true);
        inst.update(0.1f);
        assertEquals(5f, spineX(inst), EPS); // halfway through the 0.2s fade
        inst.update(0.1f);
        assertEquals(10f, spineX(inst), EPS);

        inst.setBool(inst.paramIndex("on"), false);
        inst.update(0.1f);
        assertEquals(5f, spineX(inst), EPS); // fades back
    }

    @Test
    void blendBoolResetOnActivationRestartsTheSide() {
        // true side is a ramp; with reset ON, re-activating restarts it from 0
        AnimGraphInstance inst = instance(
                blendBoolGraph(0f, true, "ramp", "idle"),
                linearX("ramp", "spine", 0f, 10f, 2f, true),
                constX("idle", "spine", 0f, 1f, true));
        int on = inst.paramIndex("on");
        inst.update(0f);
        inst.setBool(on, true);
        inst.update(0.5f);
        assertEquals(2.5f, spineX(inst), EPS); // ramp at 0.5s of 2s
        inst.setBool(on, false);
        inst.update(0.2f);
        inst.setBool(on, true);
        inst.update(0f); // reset on activation → ramp restarted
        assertEquals(0f, spineX(inst), EPS);
    }

    /**
     * Without a reset the side left behind freezes — after one more update at no weight, which is Unreal's: a cut
     * updates the pose it leaves with {@code FractionalWeight(0.0f)} and the frame's time
     * ({@code AnimNode_BlendListBase.cpp:178-182}), so the ramp runs on 0.2 s past the switch and then stops.
     */
    @Test
    void blendBoolWithoutResetFreezesTheInactiveSide() {
        AnimGraphInstance inst = instance(
                blendBoolGraph(0f, false, "ramp", "idle"),
                linearX("ramp", "spine", 0f, 10f, 2f, true),
                constX("idle", "spine", 0f, 1f, true));
        int on = inst.paramIndex("on");
        inst.update(0f);
        inst.setBool(on, true);
        inst.update(0.5f);
        assertEquals(2.5f, spineX(inst), EPS);
        inst.setBool(on, false);
        inst.update(0.2f); // the cut: the ramp's last update, to 0.7 s
        inst.update(0.4f); // frozen from here
        inst.setBool(on, true);
        inst.update(0f); // no reset → the ramp resumes where it froze
        assertEquals(3.5f, spineX(inst), EPS);
    }

    // ---- Blend Poses by Int

    @Test
    void blendIntSelectsAndClamps() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend =
                g.add(NodeTypeIds.BLEND_INT, opts("count", 3, "blendTime0", 0f, "blendTime1", 0f, "blendTime2", 0f));
        for (int i = 0; i < 3; i++) {
            IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "c" + i));
            g.wire(seq, "pose", blend, "pose" + i);
        }
        IRNode get = g.add(NodeTypeIds.VAR_GET, opts("var", "sel"));
        g.wire(get, "out", blend, "index");
        g.wire(blend, "pose", out, "result");
        g.var("sel", VarType.INT, 0f);

        AnimGraphInstance inst = instance(
                g.build(),
                constX("c0", "spine", 1f, 1f, true),
                constX("c1", "spine", 2f, 1f, true),
                constX("c2", "spine", 3f, 1f, true));
        int sel = inst.paramIndex("sel");
        inst.update(0f);
        assertEquals(1f, spineX(inst), EPS);
        inst.setInt(sel, 2);
        inst.update(0f);
        assertEquals(3f, spineX(inst), EPS);
        inst.setInt(sel, 99); // clamps to the last input
        inst.update(0f);
        assertEquals(3f, spineX(inst), EPS);
        inst.setInt(sel, -5); // clamps to the first
        inst.update(0f);
        assertEquals(1f, spineX(inst), EPS);
    }

    // ---- pose caches

    @Test
    void cachedPoseIsSharedAndAdvancesOnce() {
        // save "C" ← ramp; two Uses feed a 0.5 blend — result must equal the single cache value
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode save = g.add(NodeTypeIds.SAVE_CACHED_POSE, opts("name", "C"));
        IRNode ramp = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "ramp"));
        g.wire(ramp, "pose", save, "pose");
        IRNode use1 = g.add(NodeTypeIds.USE_CACHED_POSE, opts("name", "C"));
        IRNode use2 = g.add(NodeTypeIds.USE_CACHED_POSE, opts("name", "C"));
        IRNode blend = g.add(NodeTypeIds.BLEND, opts("pin.alpha", 0.5f));
        g.wire(use1, "pose", blend, "a");
        g.wire(use2, "pose", blend, "b");
        g.wire(blend, "pose", out, "result");

        AnimGraphInstance inst = instance(g.build(), linearX("ramp", "spine", 0f, 10f, 2f, true));
        inst.update(0.5f); // frame 1: gate was 0 (no users last frame) → cache frozen at t=0
        assertEquals(0f, spineX(inst), EPS);
        inst.update(0.5f); // frame 2: gate open → cache advances 0.5s → 2.5 (blend of two identical uses)
        assertEquals(2.5f, spineX(inst), EPS);
        inst.update(0.5f);
        assertEquals(5f, spineX(inst), EPS); // advanced once per frame, not once per use
    }

    /**
     * A state machine behind a Save Cached Pose is still the machine that is playing. The
     * inspection walk covered the main roots only, so a graph whose locomotion was cached to be
     * read twice — a layered blend's base and an upper-body slot's source — reported no machine
     * at all, and every "which set is playing" assertion on it read an empty list.
     */
    @Test
    void aStateMachineInsideACachedPoseIsListedAsRunning() {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode idle = sm.add(NodeTypeIds.STATE, opts("name", "Idle"));
        sm.wire(entry, "out", idle, "in");
        sm.nest(idle.id().toString(), clipBody("ramp"));

        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode machine = g.add(NodeTypeIds.STATE_MACHINE);
        g.nest(machine.id().toString(), sm.build());
        IRNode save = g.add(NodeTypeIds.SAVE_CACHED_POSE, opts("name", "Loco"));
        g.wire(machine, "pose", save, "pose");
        IRNode use = g.add(NodeTypeIds.USE_CACHED_POSE, opts("name", "Loco"));
        g.wire(use, "pose", out, "result");
        AnimGraphInstance inst = instance(g.build(), linearX("ramp", "spine", 0f, 10f, 2f, true));
        inst.update(0.1f); // primes the cache's gate
        inst.update(0.1f); // the cache pass runs the machine
        assertEquals(List.of("Idle"), inst.activeStateNames(), "the cached machine ran this frame");
        assertEquals("Idle", inst.activeStateName());
    }

    @Test
    void cacheValidation() {
        // unknown use
        GB g1 = new GB(IRGraph.ANIMGRAPH);
        IRNode out1 = g1.add(NodeTypeIds.OUTPUT_POSE);
        IRNode use = g1.add(NodeTypeIds.USE_CACHED_POSE, opts("name", "nope"));
        g1.wire(use, "pose", out1, "result");
        CompileResult r1 = AnimGraphCompiler.compile(g1.build());
        assertFalse(r1.success());
        assertTrue(r1.report().errors().toString().contains("unknown cached pose"));

        // duplicate save name
        GB g2 = new GB(IRGraph.ANIMGRAPH);
        g2.add(NodeTypeIds.OUTPUT_POSE);
        g2.add(NodeTypeIds.SAVE_CACHED_POSE, opts("name", "C"));
        g2.add(NodeTypeIds.SAVE_CACHED_POSE, opts("name", "C"));
        CompileResult r2 = AnimGraphCompiler.compile(g2.build());
        assertFalse(r2.success());
        assertTrue(r2.report().errors().toString().contains("duplicate cached pose"));

        // cycle: save A ← use A
        GB g3 = new GB(IRGraph.ANIMGRAPH);
        g3.add(NodeTypeIds.OUTPUT_POSE);
        IRNode saveA = g3.add(NodeTypeIds.SAVE_CACHED_POSE, opts("name", "A"));
        IRNode useA = g3.add(NodeTypeIds.USE_CACHED_POSE, opts("name", "A"));
        g3.wire(useA, "pose", saveA, "pose");
        CompileResult r3 = AnimGraphCompiler.compile(g3.build());
        assertFalse(r3.success());
        assertTrue(r3.report().errors().toString().contains("cycle"));
    }

    @Test
    void saveAsPoseSourceIsRejected() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode save = g.add(NodeTypeIds.SAVE_CACHED_POSE, opts("name", "C"));
        g.wire(save, "pose", out, "result"); // save has no pose output
        CompileResult result = AnimGraphCompiler.compile(g.build());
        assertFalse(result.success());
        assertTrue(result.report().errors().toString().contains("no pose output"));
    }
}

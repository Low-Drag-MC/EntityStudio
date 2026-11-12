package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Two-phase evaluation on compiled graphs: sequence playback, blending, relevancy pruning
 * (frozen time), event collection and per-bone layering.
 */
public class AnimGraphInstanceTest {

    private static final int SPINE = 1;
    private static final int ARM = 2;
    private static final float EPS = 1e-4f;

    private static AnimGraphInstance instance(IRGraph ir, Clip... clips) {
        Skeleton skeleton = skeleton3();
        CompiledAnimGraph graph = compileOk(ir);
        AnimGraphBinding binding = AnimGraphBinding.bind(graph, skeleton, resolver(clips));
        return binding.newInstance();
    }

    private static float spineX(AnimGraphInstance inst) {
        LocalPose pose = new LocalPose(3);
        inst.evaluate(pose);
        return pose.tx(SPINE);
    }

    @Test
    void sequencePlaysClip() {
        IRGraph ir = clipBody("walk");
        AnimGraphInstance inst = instance(ir, linearX("walk", "spine", 0, 10, 1f, true));
        inst.update(0.25f);
        assertEquals(2.5f, spineX(inst), EPS);
        inst.update(0.25f);
        assertEquals(5f, spineX(inst), EPS);
    }

    @Test
    void loopingWrapsAndOnceClamps() {
        // same clip, one looping node and one forced ONCE
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "walk", "loop", "Once"));
        g.wire(seq, "pose", out, "result");
        AnimGraphInstance once = instance(g.build(), linearX("walk", "spine", 0, 10, 1f, true));
        once.update(1.5f);
        assertEquals(10f, spineX(once), 1e-3f); // clamped at end despite the looping clip

        AnimGraphInstance loop = instance(clipBody("walk"), linearX("walk", "spine", 0, 10, 1f, true));
        loop.update(1.25f); // wraps to 0.25
        assertEquals(2.5f, spineX(loop), EPS);
    }

    @Test
    void blendMixesByAlphaParameter() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode a = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "low"));
        IRNode b = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "high"));
        IRNode get = g.add(NodeTypeIds.VAR_GET, opts("var", "alpha"));
        g.wire(blend, "pose", out, "result");
        g.wire(a, "pose", blend, "a");
        g.wire(b, "pose", blend, "b");
        g.wire(get, "out", blend, "alpha");
        g.var("alpha", VarType.FLOAT, 0f);

        AnimGraphInstance inst =
                instance(g.build(), constX("low", "spine", 0f, 1f, true), constX("high", "spine", 10f, 1f, true));
        inst.update(0f);
        assertEquals(0f, spineX(inst), EPS);

        inst.setFloat(inst.paramIndex("alpha"), 0.5f);
        inst.update(0f);
        assertEquals(5f, spineX(inst), EPS);

        inst.setFloat(inst.paramIndex("alpha"), 1f);
        inst.update(0f);
        assertEquals(10f, spineX(inst), EPS);
    }

    @Test
    void prunedBranchFreezesTime() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode a = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode b = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "b"));
        IRNode get = g.add(NodeTypeIds.VAR_GET, opts("var", "alpha"));
        g.wire(blend, "pose", out, "result");
        g.wire(a, "pose", blend, "a");
        g.wire(b, "pose", blend, "b");
        g.wire(get, "out", blend, "alpha");
        g.var("alpha", VarType.FLOAT, 0f);

        // b: 20 → 30 over 2s; frozen at t=0 while alpha=0
        AnimGraphInstance inst =
                instance(g.build(), linearX("a", "spine", 0, 10, 2f, true), linearX("b", "spine", 20, 30, 2f, true));
        inst.update(0.5f);
        inst.update(0.5f); // a advanced 1s; b never updated
        inst.setFloat(inst.paramIndex("alpha"), 1f);
        inst.update(0f);
        // if b's time had advanced with a, this would be 25; frozen means still at start
        assertEquals(20f, spineX(inst), EPS);
    }

    @Test
    void eventsFireInIntervalAndBackwardsAlike() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "walk"));
        IRNode get = g.add(NodeTypeIds.VAR_GET, opts("var", "rate"));
        g.wire(seq, "pose", out, "result");
        g.wire(get, "out", seq, "playRate");
        g.var("rate", VarType.FLOAT, 1f);

        Clip clip = withNotifies(
                "walk",
                "spine",
                1f,
                true,
                com.lowdragmc.entitystudio.core.notify.TestNotifies.point(0f, "start"),
                com.lowdragmc.entitystudio.core.notify.TestNotifies.point(0.5f, "half"));
        AnimGraphInstance inst = instance(g.build(), clip);
        List<String> fired = new ArrayList<>();
        inst.addNotifyListener(fire -> fired.add(fire.name()));

        inst.update(0.3f); // (−ε, 0.3]: fires "start" only
        inst.dispatchNotifies(0.3f);
        assertEquals(List.of("start"), fired);

        fired.clear();
        inst.update(0.3f); // (0.3, 0.6]: fires "half"
        inst.dispatchNotifies(0.3f);
        assertEquals(List.of("half"), fired);

        fired.clear();
        inst.setFloat(inst.paramIndex("rate"), -1f);
        inst.update(0.3f); // 0.6 -> 0.3 backwards: crosses "half" (0.5) — Unreal's backward rule
        inst.dispatchNotifies(0.3f);
        assertEquals(List.of("half"), fired);

        fired.clear();

        inst.setFloat(inst.paramIndex("rate"), 1f);
        inst.update(0.8f); // 0.3 → 1.1: fires "half" (0.5) then "start" of the next lap (1.0)
        inst.dispatchNotifies(0.8f);
        assertEquals(List.of("half", "start"), fired);
    }

    @Test
    void layeredBlendPerBoneMasksByBranchFilter() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode layered = g.add(
                NodeTypeIds.LAYERED_BLEND_PER_BONE,
                opts(
                        "layers", 1,
                        "layer0.bones", new String[] {"arm"},
                        "layer0.depths", new int[] {0}));
        IRNode base = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "base"));
        IRNode wave = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "wave"));
        g.wire(layered, "pose", out, "result");
        g.wire(base, "pose", layered, "base");
        g.wire(wave, "pose", layered, "blend0");

        // base animates spine and arm; the layer animates both too but only the arm branch may win
        Clip baseClip = new Clip(
                "base",
                1f,
                true,
                new com.lowdragmc.entitystudio.core.clip.Track[] {
                    linearXTrack("spine", 5, 5, 1f), linearXTrack("arm", 1, 1, 1f)
                },
                Clip.NO_NOTIFIES,
                null);
        Clip waveClip = new Clip(
                "wave",
                1f,
                true,
                new com.lowdragmc.entitystudio.core.clip.Track[] {
                    linearXTrack("spine", 99, 99, 1f), linearXTrack("arm", 7, 7, 1f)
                },
                Clip.NO_NOTIFIES,
                null);

        AnimGraphInstance inst = instance(g.build(), baseClip, waveClip);
        inst.update(0f);
        LocalPose pose = new LocalPose(3);
        inst.evaluate(pose);
        assertEquals(5f, pose.tx(SPINE), EPS); // spine excluded from the layer
        assertEquals(7f, pose.tx(ARM), EPS); // arm branch overridden by the layer
        assertEquals(0f, pose.tx(0), EPS); // root untouched (bind pose)
    }

    @Test
    void unresolvedClipDegradesToBindPoseWithDiagnostic() {
        CompiledAnimGraph graph = compileOk(clipBody("missing"));
        AnimGraphBinding binding = AnimGraphBinding.bind(graph, skeleton3(), resolver());
        assertFalse(binding.diagnostics().isEmpty());
        AnimGraphInstance inst = binding.newInstance();
        inst.update(0.5f);
        assertEquals(0f, spineX(inst), EPS);
    }

    @Test
    void resetToInitialRestartsPlayback() {
        AnimGraphInstance inst = instance(clipBody("walk"), linearX("walk", "spine", 0, 10, 1f, true));
        inst.update(0.5f);
        assertEquals(5f, spineX(inst), EPS);
        inst.resetToInitial();
        inst.update(0f);
        assertEquals(0f, spineX(inst), EPS);
    }

    private static List<GraphEvent> drain(AnimGraphInstance inst) {
        List<GraphEvent> out = new ArrayList<>();
        inst.drainEvents(out::add);
        return out;
    }
}

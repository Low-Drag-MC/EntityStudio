package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Blend Space evaluation end to end (design doc 06 §5.7): IR → compile → bind → run. The headline
 * property is the shared normalized phase — a 1.2s walk and a 0.6s run blended together must stay
 * locked to each other, which is what stops the feet sliding.
 */
public class BlendSpaceNodeTest {

    private static final int SPINE = 1;
    private static final float EPS = 1e-3f;

    /** spine-x holds {@code value} for the whole clip, so the blended pose reads out the weights. */
    private static Clip flat(String name, float value, float duration) {
        return constX(name, "spine", value, duration, true);
    }

    private static BlendSpace speedSpace(float... sampleSpeeds) {
        List<BlendSpace.Sample> samples = new java.util.ArrayList<>();
        for (int i = 0; i < sampleSpeeds.length; i++) {
            samples.add(new BlendSpace.Sample("clip" + i, sampleSpeeds[i], 0f));
        }
        return new BlendSpace("locomotion", new BlendSpace.Axis("Speed", 0f, 600f, 0f), null, samples);
    }

    /** One Blend Space node driven by a Speed variable. */
    private static IRGraph graph() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Speed", VarType.FLOAT, 0f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blendSpace = g.add(NodeTypeIds.BLEND_SPACE, opts("blendSpace", "locomotion"));
        IRNode speed = g.add(NodeTypeIds.VAR_GET, opts("var", "Speed"));
        g.wire(speed, "out", blendSpace, "x");
        g.wire(blendSpace, "pose", out, "result");
        return g.build();
    }

    private static AnimGraphInstance instance(BlendSpace space, Clip... clips) {
        CompileResult result = AnimGraphCompiler.compile(graph());
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        Map<String, Clip> byName = new java.util.HashMap<>();
        for (Clip clip : clips) {
            byName.put(clip.name(), clip);
        }
        AnimGraphBinding binding = AnimGraphBinding.bind(result.graph(), skeleton3(),
                byName::get, name -> name.equals(space.name()) ? space : null);
        assertTrue(binding.diagnostics().isEmpty(), () -> "binding: " + binding.diagnostics());
        return binding.newInstance();
    }

    private static float spineX(AnimGraphInstance instance) {
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose.tx(SPINE);
    }

    private static void setSpeed(AnimGraphInstance instance, float speed) {
        instance.setFloat(instance.paramIndex("Speed"), speed);
    }

    // ---- weights reach the pose

    @Test
    void blendsBetweenSamplesByInput() {
        AnimGraphInstance instance = instance(speedSpace(0f, 600f),
                flat("clip0", 0f, 1f), flat("clip1", 10f, 1f));

        setSpeed(instance, 0f);
        instance.update(0f);
        assertEquals(0f, spineX(instance), EPS, "all idle");

        setSpeed(instance, 600f);
        instance.update(0f);
        assertEquals(10f, spineX(instance), EPS, "all run");

        setSpeed(instance, 300f);
        instance.update(0f);
        assertEquals(5f, spineX(instance), EPS, "half and half");
    }

    @Test
    void unresolvedBlendSpaceDegradesToBindPose() {
        CompileResult result = AnimGraphCompiler.compile(graph());
        assertTrue(result.success());
        AnimGraphBinding binding = AnimGraphBinding.bind(result.graph(), skeleton3(),
                resolver(), name -> null);
        assertFalse(binding.diagnostics().isEmpty(), "a missing blend space must be diagnosed");
        AnimGraphInstance instance = binding.newInstance();
        instance.update(0.1f);
        assertEquals(0f, spineX(instance), EPS, "bind pose, not a crash");
    }

    // ---- the point of the whole thing: one shared phase

    /**
     * Walk is 1.2s, run 0.6s. Halfway between them the blend must run at 0.9s per cycle, and BOTH
     * samples must be at the same fraction of their own cycle at all times.
     */
    @Test
    void samplesShareOneNormalizedPhaseAtTheBlendedRate() {
        BlendSpace space = speedSpace(0f, 600f);
        AnimGraphInstance instance = instance(space, flat("clip0", 0f, 1.2f), flat("clip1", 10f, 0.6f));
        setSpeed(instance, 300f);

        instance.update(0f);
        var player = playerOf(instance);
        assertEquals(0f, player.playbackRatio(instance), EPS);

        // a quarter of the blended 0.9s cycle
        instance.update(0.225f);
        assertEquals(0.25f, player.playbackRatio(instance), EPS,
                "phase advances at the weighted duration, not either clip's own");

        instance.update(0.675f);
        assertEquals(0f, player.playbackRatio(instance), 1e-2, "one full cycle wraps back to the start");
    }

    @Test
    void blendedRateFollowsTheWeights() {
        BlendSpace space = speedSpace(0f, 600f);
        AnimGraphInstance instance = instance(space, flat("clip0", 0f, 1f), flat("clip1", 10f, 0.5f));
        var player = playerOf(instance);

        setSpeed(instance, 0f);          // pure walk: 1s cycle
        instance.update(0f);
        instance.update(0.5f);
        assertEquals(0.5f, player.playbackRatio(instance), EPS);

        instance.resetToInitial();
        setSpeed(instance, 600f);        // pure run: 0.5s cycle, so the same dt is a whole lap
        instance.update(0f);
        instance.update(0.5f);
        assertEquals(0f, player.playbackRatio(instance), 1e-2);
    }

    // ---- smoothing

    @Test
    void axisSmoothingEasesTheInputInsteadOfSnapping() {
        BlendSpace smoothed = new BlendSpace("locomotion",
                new BlendSpace.Axis("Speed", 0f, 600f, 0.5f), null,
                List.of(new BlendSpace.Sample("clip0", 0f, 0f), new BlendSpace.Sample("clip1", 600f, 0f)));
        AnimGraphInstance instance = instance(smoothed, flat("clip0", 0f, 1f), flat("clip1", 10f, 1f));

        setSpeed(instance, 0f);
        instance.update(0f);
        assertEquals(0f, spineX(instance), EPS);

        // snap the input to the far end: the blend must NOT get there in one frame
        setSpeed(instance, 600f);
        instance.update(0.05f);
        float afterOneFrame = spineX(instance);
        assertTrue(afterOneFrame > 0f && afterOneFrame < 3f,
                "smoothing must ease in, got " + afterOneFrame);

        for (int i = 0; i < 200; i++) {
            instance.update(0.05f);
        }
        assertEquals(10f, spineX(instance), 0.05f, "and still converge");
    }

    /** Re-entering a state must not walk the blend across the space from a stale input. */
    @Test
    void smoothingSnapsOnReset() {
        BlendSpace smoothed = new BlendSpace("locomotion",
                new BlendSpace.Axis("Speed", 0f, 600f, 0.5f), null,
                List.of(new BlendSpace.Sample("clip0", 0f, 0f), new BlendSpace.Sample("clip1", 600f, 0f)));
        AnimGraphInstance instance = instance(smoothed, flat("clip0", 0f, 1f), flat("clip1", 10f, 1f));
        setSpeed(instance, 600f);
        instance.update(0.016f);
        assertEquals(10f, spineX(instance), EPS, "first frame after a reset snaps to the input");
    }

    // ---- play rate (FAnimNode_BlendSpacePlayer::PlayRate)

    /** The same graph with the Play Rate pin driven by a variable of its own. */
    private static IRGraph ratedGraph() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Speed", VarType.FLOAT, 0f);
        g.var("Rate", VarType.FLOAT, 1f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blendSpace = g.add(NodeTypeIds.BLEND_SPACE, opts("blendSpace", "locomotion"));
        IRNode speed = g.add(NodeTypeIds.VAR_GET, opts("var", "Speed"));
        IRNode rate = g.add(NodeTypeIds.VAR_GET, opts("var", "Rate"));
        g.wire(speed, "out", blendSpace, "x");
        g.wire(rate, "out", blendSpace, "playRate");
        g.wire(blendSpace, "pose", out, "result");
        return g.build();
    }

    private static AnimGraphInstance ratedInstance(BlendSpace space, Clip... clips) {
        CompileResult result = AnimGraphCompiler.compile(ratedGraph());
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        Map<String, Clip> byName = new java.util.HashMap<>();
        for (Clip clip : clips) {
            byName.put(clip.name(), clip);
        }
        AnimGraphBinding binding = AnimGraphBinding.bind(result.graph(), skeleton3(),
                byName::get, name -> name.equals(space.name()) ? space : null);
        assertTrue(binding.diagnostics().isEmpty(), () -> "binding: " + binding.diagnostics());
        return binding.newInstance();
    }

    private static void setRate(AnimGraphInstance instance, float rate) {
        instance.setFloat(instance.paramIndex("Rate"), rate);
    }

    /**
     * A 1s cycle at rate 2 is a whole lap in half a second — the reason the pin exists, for a set
     * whose cycles are authored in place and so have no stride to match a travel speed against.
     */
    @Test
    void playRateScalesTheSharedPhase() {
        AnimGraphInstance instance = ratedInstance(speedSpace(0f, 600f),
                flat("clip0", 0f, 1f), flat("clip1", 10f, 1f));
        var player = playerOf(instance);
        setSpeed(instance, 0f);
        setRate(instance, 2f);

        instance.update(0f);
        assertEquals(0f, player.playbackRatio(instance), EPS);
        instance.update(0.25f);
        assertEquals(0.5f, player.playbackRatio(instance), EPS,
                "half a second at rate 2 is half of a one-second cycle... twice");
        instance.update(0.25f);
        assertEquals(0f, player.playbackRatio(instance), 1e-2, "and the lap wraps");
    }

    /** Rate 1 leaves the blended duration exactly as it was — every space authored before the pin. */
    @Test
    void playRateOfOneChangesNothing() {
        AnimGraphInstance instance = ratedInstance(speedSpace(0f, 600f),
                flat("clip0", 0f, 1f), flat("clip1", 10f, 1f));
        var player = playerOf(instance);
        setSpeed(instance, 0f);
        setRate(instance, 1f);
        instance.update(0f);
        instance.update(0.5f);
        assertEquals(0.5f, player.playbackRatio(instance), EPS);
    }

    /**
     * ⚠️ And the cycle length the node <b>reports</b> is the rate-scaled one, because that is what a
     * sync group would adopt from it: a leader playing at twice speed whose followers ran at the
     * unscaled length would be the desynchronised set the group exists to prevent.
     * {@code SequencePlayerNode.naturalDuration} divides by the rate for the same reason.
     */
    @Test
    void playRateScalesTheCycleASyncGroupWouldAdopt() {
        AnimGraphInstance instance = ratedInstance(speedSpace(0f, 600f),
                flat("clip0", 0f, 2f), flat("clip1", 10f, 2f));
        var player = playerOf(instance);
        setSpeed(instance, 0f);

        setRate(instance, 1f);
        instance.update(0f);
        assertEquals(2f, player.naturalDuration(instance), EPS, "unscaled, it is the blended length");

        setRate(instance, 4f);
        instance.update(0f);
        assertEquals(0.5f, player.naturalDuration(instance), EPS, "at rate 4 the cycle is a quarter");

        // ⚠️ Clamped rather than allowed to report a negative or an infinite cycle — a rate of zero
        // means "frozen", and a group cannot adopt a cycle of no length.
        setRate(instance, 0f);
        instance.update(0f);
        assertTrue(player.naturalDuration(instance) > 0f,
                "a frozen rate must not report a zero or negative cycle, got "
                        + player.naturalDuration(instance));
    }

    private static com.lowdragmc.entitystudio.core.animgraph.nodes.PhasedPlayer playerOf(AnimGraphInstance instance) {
        var found = new com.lowdragmc.entitystudio.core.animgraph.nodes.PhasedPlayer[1];
        instance.binding().graph().mainRoot().visitSubtree(node -> {
            if (node instanceof com.lowdragmc.entitystudio.core.animgraph.nodes.PhasedPlayer player) {
                found[0] = player;
            }
        });
        assertNotNull(found[0], "the graph should contain a blend space player");
        return found[0];
    }
}

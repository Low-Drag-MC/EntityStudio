package com.lowdragmc.entitystudio.core.animgraph.ir;

import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import java.util.List;
import java.util.Map;

/**
 * The intermediate representation of an animation graph — the compiler back-end's input and the runtime's load
 * contract (persisted as the {@code ir} segment of the graph asset, design doc 07 §2/§7). Produced by the editor
 * front-end (a mechanical translation of the edit-time graph model) or by hand in tests.
 *
 * <p>Purely structural: no validation happens here; the back-end ({@code AnimGraphCompiler}) owns all semantic checks.
 *
 * @param irVersion      format version, {@link #CURRENT_VERSION}
 * @param graphType      one of {@link #ANIMGRAPH}, {@link #STATE_MACHINE}, {@link #TRANSITION_RULE}, {@link #LAYER}
 * @param nodes          nodes in editor order (order is the tie-breaker for equal-priority transitions)
 * @param wires          connections; transition wires carry attrs + a nested rule graph key
 * @param variables      the blueprint's variable table — only meaningful on the root graph
 * @param nested         nested graphs keyed by owner: node uuid string (state machine body, state body), a wire's
 *                       {@link IRWire#nestedKey()} (transition rule), or {@link #layerKey(String)} (an animation
 *                       layer's body)
 * @param rootMotionMode how clip root motion is treated — blueprint-level, so like {@code variables} only meaningful on
 *                       the root graph
 * @param layers         the animation layers this blueprint declares, root graph only; each body lives in
 *                       {@code nested} under {@link #layerKey(String)}
 */
public record IRGraph(
        int irVersion,
        String graphType,
        List<IRNode> nodes,
        List<IRWire> wires,
        List<IRVariable> variables,
        Map<String, IRGraph> nested,
        RootMotionMode rootMotionMode,
        List<IRLayer> layers) {

    public static final int CURRENT_VERSION = 1;

    /** Nested graphs and hand-built test fixtures never carry a mode or layers of their own. */
    public IRGraph(
            int irVersion,
            String graphType,
            List<IRNode> nodes,
            List<IRWire> wires,
            List<IRVariable> variables,
            Map<String, IRGraph> nested) {
        this(irVersion, graphType, nodes, wires, variables, nested, RootMotionMode.DEFAULT, List.of());
    }

    /** For a graph that declares no layers. */
    public IRGraph(
            int irVersion,
            String graphType,
            List<IRNode> nodes,
            List<IRWire> wires,
            List<IRVariable> variables,
            Map<String, IRGraph> nested,
            RootMotionMode rootMotionMode) {
        this(irVersion, graphType, nodes, wires, variables, nested, rootMotionMode, List.of());
    }

    /** The same graph under a different root motion mode — how the preview forces in-place playback. */
    public IRGraph withRootMotionMode(RootMotionMode mode) {
        return mode == rootMotionMode
                ? this
                : new IRGraph(irVersion, graphType, nodes, wires, variables, nested, mode, layers);
    }

    public static final String ANIMGRAPH = "animgraph";
    public static final String STATE_MACHINE = "state_machine";
    public static final String TRANSITION_RULE = "transition_rule";
    /**
     * An animation layer's body: an {@link #ANIMGRAPH} that may also read the poses its caller passed in
     * ({@code anim.layer_input_pose}). Its own type so the editor can offer that node in a layer and nowhere else —
     * "you cannot pick it" is a stronger rule than "it is an error if you do".
     */
    public static final String LAYER = "layer";

    /** Where an animation layer's body sits in {@link #nested()}. */
    public static String layerKey(String layerName) {
        return "layer:" + layerName;
    }

    public IRGraph {
        nodes = List.copyOf(nodes);
        wires = List.copyOf(wires);
        variables = List.copyOf(variables);
        nested = Map.copyOf(nested);
        layers = List.copyOf(layers);
    }
}

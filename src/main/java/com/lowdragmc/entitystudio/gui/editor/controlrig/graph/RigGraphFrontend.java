package com.lowdragmc.entitystudio.gui.editor.controlrig.graph;

import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeShape;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.Constant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeOption;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * A rig graph as the editor holds it, made into the graph the game compiles ({@link RigGraph}): each
 * {@link RigGraphNode} a node, each wire a link, each value typed on a pin that is not what the pin starts at a
 * value. Where the nodes are, their comments and their colours are the editor's and stay behind.
 *
 * <p>A node's number in the graph that comes out is its place among the editor's nodes, and {@link Result#nodes}
 * says which editor node each number is: what the compiler says about a node by number is said about that one.
 */
public final class RigGraphFrontend {

    private RigGraphFrontend() {}

    /**
     * What a graph came to.
     *
     * @param nodes for each node's number in {@code graph}, the editor node it was made from
     */
    public record Result(RigGraph graph, Map<Integer, UUID> nodes) {}

    /**
     * @param functions the functions this graph may call, already translated; they go into what comes out, since a
     *                  graph carries the functions it calls
     */
    public static Result translate(RigEditorGraph graph, Map<String, RigGraph.Function> functions) {
        return translate(graph.graphModel, functions);
    }

    public static Result translate(GraphModel model, Map<String, RigGraph.Function> functions) {
        // a pin with a wire on it takes the wire's value: what was typed on it before is not said
        Set<String> wired = new HashSet<>();
        for (WireModel wire : model.getWireModels()) {
            if (wire != null && wire.getToPort() != null && wire.getToPort().getNodeModel() != null) {
                wired.add(wire.getToPort().getNodeModel().getUid() + "|"
                        + wire.getToPort().getPortId());
            }
        }
        List<RigGraph.Node> nodes = new ArrayList<>();
        Map<UUID, Integer> numbers = new HashMap<>();
        Map<Integer, UUID> origins = new LinkedHashMap<>();
        Map<UUID, List<RigNodeShape.Pin>> shapes = new HashMap<>();
        // A node drawn from a graph keeps the number it had there; the first of two that claim one (a node copied)
        // has it. The rest are numbered from 1 with what is free, which for a graph put down in the editor is 1, 2,
        // 3… in the order the nodes are drawn.
        Set<Integer> taken = new HashSet<>();
        Map<UUID, Integer> kept = new HashMap<>();
        for (AbstractNodeModel each : model.getNodeModels()) {
            if (each instanceof NodeModel node
                    && each instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RigGraphNode rigNode
                    && !rigNode.kind().isEmpty()
                    && rigNode.number() >= 0
                    && taken.add(rigNode.number())) {
                kept.put(node.getUid(), rigNode.number());
            }
        }
        int free = 1;
        for (AbstractNodeModel each : model.getNodeModels()) {
            // deleting a node leaves a hole in the model's list
            if (!(each instanceof NodeModel node)
                    || !(each instanceof ICustomNodeModel custom)
                    || !(custom.getNode() instanceof RigGraphNode rigNode)
                    || rigNode.kind().isEmpty()) {
                continue;
            }
            Integer given = kept.get(node.getUid());
            if (given == null) {
                while (taken.contains(free)) {
                    free++;
                }
                given = free;
                taken.add(free);
            }
            int number = given;
            List<RigNodeShape.Pin> shape = rigNode.shape();
            nodes.add(new RigGraph.Node(
                    number,
                    rigNode.kind(),
                    rigNode.ref(),
                    rigNode.types(),
                    rigNode.count(),
                    values(node, shape, wired)));
            numbers.put(node.getUid(), number);
            origins.put(number, node.getUid());
            shapes.put(node.getUid(), shape);
        }
        List<RigGraph.Link> links = new ArrayList<>();
        for (WireModel wire : model.getWireModels()) {
            if (wire == null) {
                continue;
            }
            var from = wire.getFromPort();
            var to = wire.getToPort();
            if (from == null || to == null || from.getNodeModel() == null || to.getNodeModel() == null) {
                continue;
            }
            Integer fromNode = numbers.get(from.getNodeModel().getUid());
            Integer toNode = numbers.get(to.getNodeModel().getUid());
            if (fromNode == null || toNode == null) {
                continue;
            }
            // a wire left on a pin its node no longer has is the editor's to show, not the graph's to run
            String fromPin = RigGraphNode.pinName(from.getPortId());
            String toPin = to.getPortId();
            if (pin(shapes.get(from.getNodeModel().getUid()), fromPin, false) == null
                    || pin(shapes.get(to.getNodeModel().getUid()), toPin, true) == null) {
                continue;
            }
            links.add(new RigGraph.Link(fromNode, fromPin, toNode, toPin));
        }
        return new Result(new RigGraph(nodes, links, functions), origins);
    }

    @Nullable
    private static RigNodeShape.Pin pin(List<RigNodeShape.Pin> shape, String name, boolean input) {
        for (RigNodeShape.Pin pin : shape) {
            if (pin.input() == input && pin.name().equals(name)) {
                return pin;
            }
        }
        return null;
    }

    /**
     * What is typed on a node's pins, as text, for the pins where that is not what the pin starts at anyway: a
     * graph says only what its author said.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Map<String, String> values(NodeModel node, List<RigNodeShape.Pin> shape, Set<String> wired) {
        Map<String, String> values = new LinkedHashMap<>();
        Map<String, Constant> constants = node.getInputConstantsById();
        Map<String, String> optionPorts = new HashMap<>();
        for (NodeOption option : node.getNodeOptions()) {
            optionPorts.put(option.id, option.portModel.getUniqueName());
        }
        for (RigNodeShape.Pin pin : shape) {
            if (!pin.input()
                    || pin.isExecution()
                    || !pin.type().hasText()
                    || wired.contains(node.getUid() + "|" + pin.name())) {
                continue;
            }
            String port = pin.constant() ? optionPorts.get(pin.name()) : pin.name();
            Object value = port == null ? null : valueOf(constants.get(port));
            if (value == null) {
                continue;
            }
            RigType type = pin.type();
            Object start = pin.defaultValue() != null ? pin.defaultValue() : type.defaultValue();
            if (!type.valueClass().isInstance(value) || type.same(value, start)) {
                continue;
            }
            values.put(pin.name(), type.format(value));
        }
        return values;
    }

    /** A constant's value, or null: one with none throws when asked. */
    @Nullable
    private static Object valueOf(@Nullable Constant constant) {
        if (constant == null) {
            return null;
        }
        try {
            return constant.tryGetValue(Object.class).result().orElse(null);
        } catch (RuntimeException e) {
            return null;
        }
    }
}

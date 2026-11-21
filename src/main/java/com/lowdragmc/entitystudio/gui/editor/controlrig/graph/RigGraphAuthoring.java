package com.lowdragmc.entitystudio.gui.editor.controlrig.graph;

import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeShape;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * A graph the game runs ({@link RigGraph}), drawn as a graph of the editor's: a node for each of its nodes, laid
 * out to be read, with what is typed on its pins typed on theirs and its links wired. The other way from
 * {@link RigGraphFrontend}, and with it what makes a rig built in Java one that can be opened: a graph put
 * together with {@code RigGraphBuilder} is saved with this drawing of it beside it.
 *
 * <p>Also how a node is put into an editor graph by code, one at a time ({@link #add}): the node, then what it is,
 * which gives it its pins.
 */
public final class RigGraphAuthoring {

    private RigGraphAuthoring() {}

    private static final float COLUMN = 280f;
    private static final float ROW_GAP = 28f;

    /** A graph for {@code host}, drawn from {@code graph}. */
    public static RigEditorGraph draw(RigGraph graph, RigGraphHost host, String function) {
        RigEditorGraph editor = new RigEditorGraph().attach(host, function);
        fill(editor, graph);
        return editor;
    }

    /** Draws every node and link of {@code graph} into an editor graph, beside whatever it has. */
    public static void fill(RigEditorGraph editor, RigGraph graph) {
        RigNodeShape.Context context = editor.shapeContext();
        Map<Integer, List<RigNodeShape.Pin>> shapes = new HashMap<>();
        for (RigGraph.Node node : graph.nodes()) {
            shapes.put(node.id(), RigNodeShape.of(node, context));
        }
        Map<Integer, Vector2f> places = layout(graph, shapes);
        Map<Integer, NodeModel> made = new HashMap<>();
        for (RigGraph.Node node : graph.nodes()) {
            NodeModel placed = add(editor, node.kind(), node.ref(), node.types(), node.count(), places.get(node.id()));
            // by the number it has in the graph, so that made again from the drawing it has the same one
            AnimEditorNode.writeOptions(placed, Map.of(RigGraphNode.NUMBER, node.id()));
            for (Map.Entry<String, String> typed : node.values().entrySet()) {
                RigNodeShape.Pin pin = pin(shapes.get(node.id()), typed.getKey(), true);
                Object value =
                        pin == null || pin.isExecution() ? null : RigTypeHandles.parse(pin.type(), typed.getValue());
                if (value == null) {
                    continue;
                }
                if (pin.constant()) {
                    AnimEditorNode.setOptions(placed, Map.of(pin.name(), value));
                } else {
                    GraphAuthoring.setInputConstant(placed, pin.name(), value);
                }
            }
            made.put(node.id(), placed);
        }
        CustomGraphModelImpl model = editor.graphModel;
        for (RigGraph.Link link : graph.links()) {
            NodeModel from = made.get(link.fromNode());
            NodeModel to = made.get(link.toNode());
            List<RigNodeShape.Pin> fromShape = shapes.get(link.fromNode());
            RigNodeShape.Pin out = from == null ? null : pin(fromShape, link.fromPin(), false);
            if (out == null || to == null || pin(shapes.get(link.toNode()), link.toPin(), true) == null) {
                // a link to a pin its node has not got: the compiler says so of the graph it was read from
                continue;
            }
            GraphAuthoring.wire(model, from, RigGraphNode.portId(fromShape, out), to, link.toPin());
        }
    }

    /**
     * Adds a node to an editor graph and tells it what it is, which draws it with the pins that gives it.
     *
     * @param types the ids of the types it is used with
     */
    public static NodeModel add(
            RigEditorGraph editor, String kind, String ref, List<String> types, int count, @Nullable Vector2f at) {
        NodeModel node =
                GraphAuthoring.addNode(editor.graphModel, RigGraphNode.class, at == null ? new Vector2f() : at);
        describe(node, kind, ref, types, count);
        return node;
    }

    /**
     * Writes a value on one of a node's pins, as typing it there would: on the pin itself, or for a pin that is
     * typed and never wired on the option it is drawn as. Nothing for a pin the node has not got.
     */
    public static void setPin(NodeModel node, String name, Object value) {
        if (!(node instanceof ICustomNodeModel custom) || !(custom.getNode() instanceof RigGraphNode rig)) {
            return;
        }
        RigNodeShape.Pin pin = pin(rig.shape(), name, true);
        if (pin == null || pin.isExecution()) {
            return;
        }
        if (pin.constant()) {
            AnimEditorNode.setOptions(node, Map.of(pin.name(), value));
        } else {
            GraphAuthoring.setInputConstant(node, pin.name(), value);
        }
    }

    /** Tells a node what it is, all at once: it is drawn again once, with the pins the whole of it gives. */
    public static void describe(NodeModel node, String kind, String ref, List<String> types, int count) {
        Map<String, Object> options = new LinkedHashMap<>();
        options.put(RigGraphNode.KIND, kind);
        options.put(RigGraphNode.REF, ref);
        options.put(RigGraphNode.TYPES, String.join(",", types));
        options.put(RigGraphNode.COUNT, count);
        AnimEditorNode.writeOptions(node, options);
    }

    @Nullable
    private static RigNodeShape.Pin pin(@Nullable List<RigNodeShape.Pin> shape, String name, boolean input) {
        if (shape != null) {
            for (RigNodeShape.Pin pin : shape) {
                if (pin.input() == input && pin.name().equals(name)) {
                    return pin;
                }
            }
        }
        return null;
    }

    // --------------------------------------------------------------------------------------------------- layout

    /**
     * Where each node goes: in columns from left to right, a node to the right of everything wired into it, and a
     * node that only feeds others as near the first of them as that allows. Down each column in the order the
     * nodes' neighbours to the left stand, each as tall as it has pins.
     */
    private static Map<Integer, Vector2f> layout(RigGraph graph, Map<Integer, List<RigNodeShape.Pin>> shapes) {
        Map<Integer, List<Integer>> before = new HashMap<>();
        Map<Integer, List<Integer>> after = new HashMap<>();
        for (RigGraph.Link link : graph.links()) {
            before.computeIfAbsent(link.toNode(), k -> new ArrayList<>()).add(link.fromNode());
            after.computeIfAbsent(link.fromNode(), k -> new ArrayList<>()).add(link.toNode());
        }
        Map<Integer, Integer> column = new HashMap<>();
        for (RigGraph.Node node : graph.nodes()) {
            depth(node.id(), before, column, new ArrayList<>());
        }
        // what nothing is wired into sits just left of what it is wired to first, not far off at the start
        for (RigGraph.Node node : graph.nodes()) {
            if (before.containsKey(node.id()) || !after.containsKey(node.id())) {
                continue;
            }
            int nearest = Integer.MAX_VALUE;
            for (int next : after.get(node.id())) {
                nearest = Math.min(nearest, column.getOrDefault(next, 1));
            }
            column.put(node.id(), Math.max(0, nearest - 1));
        }
        Map<Integer, List<Integer>> columns = new LinkedHashMap<>();
        int last = 0;
        for (RigGraph.Node node : graph.nodes()) {
            int at = column.getOrDefault(node.id(), 0);
            columns.computeIfAbsent(at, k -> new ArrayList<>()).add(node.id());
            last = Math.max(last, at);
        }
        Map<Integer, Vector2f> places = new HashMap<>();
        Map<Integer, Float> middle = new HashMap<>();
        for (int at = 0; at <= last; at++) {
            List<Integer> nodes = columns.get(at);
            if (nodes == null) {
                continue;
            }
            // in the order of where what feeds each stands, so wires cross less
            Map<Integer, Float> wanted = new HashMap<>();
            for (int k = 0; k < nodes.size(); k++) {
                int id = nodes.get(k);
                float sum = 0f;
                int counted = 0;
                for (int from : before.getOrDefault(id, List.of())) {
                    Float y = middle.get(from);
                    if (y != null) {
                        sum += y;
                        counted++;
                    }
                }
                wanted.put(id, counted == 0 ? Float.MAX_VALUE / 2f + k : sum / counted);
            }
            nodes.sort((a, b) -> Float.compare(wanted.get(a), wanted.get(b)));
            float y = 0f;
            for (int id : nodes) {
                float height = height(shapes.get(id));
                places.put(id, new Vector2f(at * COLUMN, y));
                middle.put(id, y + height * 0.5f);
                y += height + ROW_GAP;
            }
        }
        return places;
    }

    /** The longest way to a node from anything with nothing wired into it. */
    private static int depth(
            int id, Map<Integer, List<Integer>> before, Map<Integer, Integer> known, List<Integer> on) {
        Integer done = known.get(id);
        if (done != null) {
            return done;
        }
        if (on.contains(id)) {
            // a ring of wires, which a graph that compiles has not got: stop rather than go round
            return 0;
        }
        on.add(id);
        int depth = 0;
        for (int from : before.getOrDefault(id, List.of())) {
            depth = Math.max(depth, depth(from, before, known, on) + 1);
        }
        on.remove((Integer) id);
        known.put(id, depth);
        return depth;
    }

    /** About how tall a node is drawn: its title, and a row for each pin of whichever side has more. */
    private static float height(@Nullable List<RigNodeShape.Pin> shape) {
        int in = 0;
        int out = 0;
        if (shape != null) {
            for (RigNodeShape.Pin pin : shape) {
                if (pin.input()) {
                    in++;
                } else {
                    out++;
                }
            }
        }
        return 34f + 20f * Math.max(1, Math.max(in, out));
    }
}

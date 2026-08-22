package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.GraphNodeCreationData;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * Building a graph in code, through the same model the editor's own mouse goes through.
 *
 * <p>Four operations — add a node, set an option, set an unwired port's constant, join two ports —
 * and every one of them routes into {@code CustomGraphModelImpl} rather than constructing anything
 * directly. That matters more than it looks: options define ports, so a node whose option was
 * written around the model has ports that do not exist yet, and the wire that should have failed
 * loudly instead lands on a stale port and is dropped at save time.
 *
 * <p>Lifted out of the GameTest helpers, which had it first. It is production code now because
 * {@code gui.editor.example} authors a shipping asset with it — and the test helpers delegate here,
 * so what a test builds and what the example builds cannot drift apart.
 */
public final class GraphAuthoring {

    private GraphAuthoring() {
    }

    public static NodeModel addNode(CustomGraphModelImpl model, Class<? extends Node> nodeClass) {
        return addNode(model, nodeClass, new Vector2f());
    }

    /**
     * Same, at a chosen position.
     *
     * <p>Worth having even when nothing looks at it: everything spawned at the origin overlaps into
     * an unreadable pile, and an example asset is meant to be opened and read.
     */
    public static NodeModel addNode(CustomGraphModelImpl model, Class<? extends Node> nodeClass,
                                    Vector2f position) {
        var data = new GraphNodeCreationData(model, position, SpawnFlags.DEFAULT, null);
        return (NodeModel) CustomGraphModelImpl.createNodeFromData(data, nodeClass);
    }

    /** Sets a node option's embedded value and re-defines the node — dynamic ports follow options. */
    public static void setOption(NodeModel node, String optionId, Object value) {
        AnimEditorNode.writeOption(node, optionId, value);
    }

    /** Sets an unconnected input port's embedded constant. */
    public static void setInputConstant(NodeModel node, String portId, Object value) {
        var constant = node.getInputConstantsById().get(portId);
        if (constant == null) {
            throw new IllegalStateException("No input constant for " + portId);
        }
        constant.setValue(value);
    }

    public static PortModel port(NodeModel node, String portId, boolean input) {
        for (PortModel candidate : input ? node.getInputsByDisplayOrder()
                : node.getOutputsByDisplayOrder()) {
            if (portId.equals(candidate.getPortId())) {
                return candidate;
            }
        }
        throw new IllegalArgumentException("No " + (input ? "input" : "output") + " port '"
                + portId + "' on " + node.getName());
    }

    /** Wires node A's output to node B's input, through the graph model. */
    public static void wire(CustomGraphModelImpl model, NodeModel from, String fromPort,
                            NodeModel to, String toPort) {
        connect(model, from, fromPort, to, toPort);
    }

    /**
     * The same, handing back the wire.
     *
     * <p>A state machine's transition <i>is</i> a wire, and everything about it — the rule graph, the
     * blend duration, the priority — hangs off that wire's uid. Fishing it back out of the model
     * afterwards works only while there is one, which is exactly not the case in a locomotion graph.
     */
    public static WireModel connect(CustomGraphModelImpl model, NodeModel from, String fromPort,
                                    NodeModel to, String toPort) {
        return model.createWire(port(to, toPort, true), port(from, fromPort, false));
    }

    /** The first node in {@code model} whose backing node is a {@code nodeClass}. */
    @Nullable
    public static NodeModel find(CustomGraphModelImpl model, Class<?> nodeClass) {
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel && node instanceof ICustomNodeModel custom
                    && nodeClass.isInstance(custom.getNode())) {
                return nodeModel;
            }
        }
        return null;
    }

    /** The same, but a missing one is a build error rather than a null that surfaces later. */
    public static NodeModel require(CustomGraphModelImpl model, Class<?> nodeClass) {
        NodeModel found = find(model, nodeClass);
        if (found == null) {
            throw new IllegalStateException("no " + nodeClass.getSimpleName() + " in this graph");
        }
        return found;
    }
}

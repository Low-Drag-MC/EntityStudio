package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.gui.editor.movegraph.nodes.MoveReadingEditorNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import org.joml.Vector2f;

/**
 * <b>Putting a movement graph together in code</b> — what the examples that draw one share (the boss's turn, the leash
 * turn, the knock-up): a node of an editor node class, and a reading of the body's state by its name.
 */
final class MoveGraphs {

    private MoveGraphs() {
    }

    /** A node of the editor node class {@code type}, at {@code (x, y)}. */
    static NodeModel node(CustomGraphModelImpl model, Class<?> type, float x, float y) {
        @SuppressWarnings("unchecked")
        var node = (Class<? extends Node>) type;
        return GraphAuthoring.addNode(model, node, new Vector2f(x, y));
    }

    /** The body's {@code reading} — {@code yaw}, {@code turn_rate} — as a value node. */
    static NodeModel reading(CustomGraphModelImpl model, String reading, float x, float y) {
        return reading(model, MoveReadingEditorNodes.Value.class, reading, x, y);
    }

    /** The body's {@code reading} on a reading node of {@code type} — a value, a vector. */
    static NodeModel reading(CustomGraphModelImpl model, Class<?> type, String reading, float x, float y) {
        NodeModel node = node(model, type, x, y);
        GraphAuthoring.setOption(node, "reading", reading);
        return node;
    }
}

package com.lowdragmc.entitystudio.test;

import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphBuilder;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.procedural.CheckerboardNode;
import com.lowdragmc.kilagraph.rendertype.nodes.vertex.VertexModelPositionBlock;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.BlockNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ContextNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import org.joml.Vector2f;
import org.joml.Vector3f;

/** {@link ShaderGraphBuilder} for tests, which place nothing: what is saved with the graph is what a test wired. */
public final class ShaderGraphFixtures {

    private ShaderGraphFixtures() {}

    /** A graph with its two stages and nothing on them, so what a test wires is the whole of it. */
    public static ESShaderGraph emptyGraph() {
        return ShaderGraphBuilder.empty();
    }

    public static ContextNodeModel fragment(ESShaderGraph graph) {
        return ShaderGraphBuilder.fragmentStage(graph);
    }

    /** A magenta and cyan checkerboard, unlit: colours a test finds on screen whatever lights the scene. */
    public static ESShaderGraph checkerboard() {
        ESShaderGraph graph = emptyGraph();
        addBlock(graph, ShaderGraphBuilder.vertexStage(graph), VertexModelPositionBlock.class);
        NodeModel checker = addNode(graph, CheckerboardNode.class);
        ShaderGraphBuilder.constant(checker, "colorA", new Vector3f(1.0f, 0.1f, 0.85f));
        ShaderGraphBuilder.constant(checker, "colorB", new Vector3f(0.0f, 0.95f, 1.0f));
        ShaderGraphBuilder.constant(checker, "frequency", new Vector2f(8f, 6f));
        wire(graph, addBlock(graph, fragment(graph), FragmentBaseColorBlock.class), "color", out(checker, "out"));
        return graph;
    }

    public static RenderTypeGraph.Settings settings(
            RenderTypeGraph.Settings.BlendMode blend,
            RenderTypeGraph.Settings.DepthTest depthTest,
            boolean depthWrite,
            boolean cull) {
        return ShaderGraphBuilder.settings(blend, depthTest, depthWrite, cull);
    }

    /** A blackboard variable a material can set. */
    public static VariableDeclarationModelBase exposed(
            ESShaderGraph graph, String name, TypeHandle type, Object defaultValue) {
        return ShaderGraphBuilder.exposed(graph, name, type, defaultValue);
    }

    /** A node reading the variable, its output port. */
    public static PortModel read(ESShaderGraph graph, VariableDeclarationModelBase variable) {
        return ShaderGraphBuilder.read(graph, variable, 0, 0);
    }

    /** A node as the editor adds one, so it is saved with the graph. */
    public static NodeModel addNode(ESShaderGraph graph, Class<? extends Node> type) {
        return ShaderGraphBuilder.node(graph, type, 0, 0);
    }

    /** A block in a stage, as the editor inserts one: parent known before its ports are made. */
    public static NodeModel addBlock(ESShaderGraph graph, ContextNodeModel stage, Class<? extends BlockNode> type) {
        return ShaderGraphBuilder.block(graph, stage, type);
    }

    /** Sets a node's option as its configurator does, ports redefined after. */
    public static void option(NodeModel node, String id, Object value) {
        ShaderGraphBuilder.option(node, id, value);
    }

    public static void wire(ESShaderGraph graph, NodeModel to, String input, PortModel from) {
        ShaderGraphBuilder.wire(graph, to, input, from);
    }

    public static PortModel out(NodeModel node, String id) {
        return ShaderGraphBuilder.out(node, id);
    }
}

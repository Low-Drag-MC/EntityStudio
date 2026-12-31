package com.lowdragmc.entitystudio.client.material.shadergraph;

import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.format.VertexFormatPresets;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.BlockNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.GraphNodeCreationData;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ContextNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.CustomBlockNodeModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeOption;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import org.joml.Vector2f;

/**
 * Builds a shader graph in code the way the editor builds one, so what is saved is what was wired and it opens in the
 * editor as a graph laid out where it was placed: what {@link ShaderGraphs#register} takes.
 */
public final class ShaderGraphBuilder {

    private ShaderGraphBuilder() {}

    /** A graph with its two stages and nothing on them. */
    public static ESShaderGraph empty() {
        return new ESShaderGraph() {
            @Override
            protected void initializeDefaultEntityShader() {}
        };
    }

    public static ContextNodeModel vertexStage(ESShaderGraph graph) {
        return (ContextNodeModel) graph.getVertexStageModel();
    }

    public static ContextNodeModel fragmentStage(ESShaderGraph graph) {
        return (ContextNodeModel) graph.getFragmentStageModel();
    }

    /** Where the two stages stand, the vertex stage above the fragment stage. */
    public static void placeStages(ESShaderGraph graph, float x, float vertexY, float fragmentY) {
        graph.getVertexStageModel().setPosition(new Vector2f(x, vertexY));
        graph.getFragmentStageModel().setPosition(new Vector2f(x, fragmentY));
    }

    public static RenderTypeGraph.Settings settings(
            RenderTypeGraph.Settings.BlendMode blend,
            RenderTypeGraph.Settings.DepthTest depthTest,
            boolean depthWrite,
            boolean cull) {
        return new RenderTypeGraph.Settings(
                VertexFormatPresets.ENTITY,
                RenderTypeGraph.Settings.VertexFormatMode.TRIANGLES,
                blend,
                depthTest,
                depthWrite,
                cull,
                RenderTypeGraph.Settings.OutputTarget.MAIN,
                false,
                false);
    }

    /** A node as the editor adds one, so it is saved with the graph. */
    public static NodeModel node(ESShaderGraph graph, Class<? extends Node> type, float x, float y) {
        var data = new GraphNodeCreationData(graph.graphModel, new Vector2f(x, y), SpawnFlags.DEFAULT, null);
        return (NodeModel) CustomGraphModelImpl.createNodeFromData(data, type);
    }

    /** A block in a stage, as the editor inserts one: its parent known before its ports are made. */
    public static NodeModel block(ESShaderGraph graph, ContextNodeModel stage, Class<? extends BlockNode> type) {
        BlockNode node;
        try {
            node = type.getConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        var block = new CustomBlockNodeModelImpl();
        block.setGraphModel(graph.graphModel);
        block.setSpawnFlags(SpawnFlags.DEFAULT);
        block.initCustomNode(node);
        block.setContextNodeModel(stage);
        block.onCreateNode();
        stage.insertBlock(block, -1);
        return block;
    }

    /**
     * A blackboard variable a material can set.
     *
     * @param type one the editor's blackboard offers. The vectors are {@code RenderTypeGraphTypes}': a script graph's of
     *             the same names ({@code KGTypeHandles}) have no GLSL, and are refused
     */
    public static VariableDeclarationModelBase exposed(
            ESShaderGraph graph, String name, TypeHandle type, Object defaultValue) {
        if (!graph.getVariableSupportTypes().contains(type)) {
            throw new IllegalArgumentException(
                    "a shader graph has no variable of type " + type.getIdentification() + ": '" + name + "'");
        }
        var variable = (VariableDeclarationModelBase)
                graph.graphModel.createVariable(name, type, defaultValue, VariableKind.INPUT);
        variable.setScope(VariableScope.EXPOSED);
        return variable;
    }

    /** A node reading the variable, its output port. */
    public static PortModel read(ESShaderGraph graph, VariableDeclarationModelBase variable, float x, float y) {
        return graph.graphModel
                .createVariableNode(variable, new Vector2f(x, y), null, null)
                .getOutputPort();
    }

    /** Sets a node's option as its configurator does, the ports defined again after. */
    public static void option(NodeModel node, String id, Object value) {
        for (NodeOption option : node.getNodeOptions()) {
            if (option.id.equals(id)) {
                node.getInputConstantsById()
                        .get(option.portModel.getUniqueName())
                        .setValue(value);
                node.defineNode();
                return;
            }
        }
        throw new IllegalArgumentException("no option " + id);
    }

    /** The value an input port takes while nothing is wired to it. */
    public static void constant(NodeModel node, String input, Object value) {
        var constant = node.getInputConstantsById().get(input);
        if (constant == null) {
            throw new IllegalArgumentException("no input " + input);
        }
        constant.setValue(value);
    }

    public static void wire(ESShaderGraph graph, NodeModel to, String input, PortModel from) {
        PortModel port = to.getInputsById().get(input);
        if (port == null || from == null) {
            throw new IllegalArgumentException("no input " + input + " or nothing to wire into it");
        }
        graph.graphModel.createWire(port, from);
    }

    public static PortModel out(NodeModel node, String id) {
        PortModel port = node.getOutputsById().get(id);
        if (port == null) {
            throw new IllegalArgumentException("no output " + id);
        }
        return port;
    }
}

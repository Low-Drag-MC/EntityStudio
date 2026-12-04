package com.lowdragmc.entitystudio.test;

import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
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

/** Shader graphs built in code the way the editor builds them, so what is saved with the graph is what a test wired. */
public final class ShaderGraphFixtures {

    private ShaderGraphFixtures() {}

    /** A graph with its two stages and nothing on them, so what a test wires is the whole of it. */
    public static ESShaderGraph emptyGraph() {
        return new ESShaderGraph() {
            @Override
            protected void initializeDefaultEntityShader() {}
        };
    }

    public static ContextNodeModel fragment(ESShaderGraph graph) {
        return (ContextNodeModel) graph.getFragmentStageModel();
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

    /** A blackboard variable a material can set. */
    public static VariableDeclarationModelBase exposed(
            ESShaderGraph graph, String name, TypeHandle type, Object defaultValue) {
        var variable = (VariableDeclarationModelBase)
                graph.graphModel.createVariable(name, type, defaultValue, VariableKind.INPUT);
        variable.setScope(VariableScope.EXPOSED);
        return variable;
    }

    /** A node reading the variable, its output port. */
    public static PortModel read(ESShaderGraph graph, VariableDeclarationModelBase variable) {
        return graph.graphModel
                .createVariableNode(variable, new Vector2f(), null, null)
                .getOutputPort();
    }

    /** A node as the editor adds one, so it is saved with the graph. */
    public static NodeModel addNode(ESShaderGraph graph, Class<? extends Node> type) {
        var data = new GraphNodeCreationData(graph.graphModel, new Vector2f(), SpawnFlags.DEFAULT, null);
        return (NodeModel) CustomGraphModelImpl.createNodeFromData(data, type);
    }

    /** A block in a stage, as the editor inserts one: parent known before its ports are made. */
    public static NodeModel addBlock(ESShaderGraph graph, ContextNodeModel stage, Class<? extends BlockNode> type) {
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

    /** Sets a node's option as its configurator does, ports redefined after. */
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

    public static void wire(ESShaderGraph graph, NodeModel to, String input, PortModel from) {
        graph.graphModel.createWire(to.getInputsById().get(input), from);
    }

    public static PortModel out(NodeModel node, String id) {
        return node.getOutputsById().get(id);
    }
}

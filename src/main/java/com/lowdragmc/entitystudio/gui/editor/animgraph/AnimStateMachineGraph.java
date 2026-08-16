package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.EntryEditorNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.GraphCommands;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.IGraphCommand;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.GraphNodeCreationData;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.GraphElementModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

import java.util.List;

/**
 * A state machine graph (STATE_MACHINE, design doc 06 §6): the fixed Entry node plus State
 * nodes ({@link StateNodeModel}, each nesting its ANIMGRAPH body) connected by transition
 * wires whose rules nest one level deeper. Lives as a LOCAL subgraph behind a
 * {@link StateMachineNodeModel} in an ANIMGRAPH graph.
 */
public class AnimStateMachineGraph extends Graph {

    public static final GraphNodeRegistry NODE_REGISTRY = GraphNodeRegistry.create(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "anim_state_machine"), AnimStateMachineGraph.class);

    public AnimStateMachineGraph() {
        this(true);
    }

    public AnimStateMachineGraph(boolean initialize) {
        AnimTypeHandles.init();
        if (initialize) {
            ensureFixedEntry();
        }
    }

    @Override
    public List<Class<? extends Node>> getSupportNodes() {
        return NODE_REGISTRY.getNodeClasses();
    }

    /** Entry is created automatically; states come from the graph's own context menu. */
    @Override
    public List<Class<? extends Node>> getLibrarySupportNodes() {
        return super.getLibrarySupportNodes().stream()
                .filter(node -> node != EntryEditorNode.class)
                .toList();
    }

    /** Type-matched, not reference-matched — see {@link AnimGraph#canExecuteCommand}. */
    @Override
    public boolean canExecuteCommand(IGraphCommand command) {
        if (command instanceof GraphCommands.DeleteElementsCommand delete) {
            return delete.elementsToDelete.stream().noneMatch(AnimStateMachineGraph::isFixedNode);
        }
        return super.canExecuteCommand(command);
    }

    public static boolean isFixedNode(GraphElementModel model) {
        return model instanceof ICustomNodeModel custom && custom.getNode() instanceof EntryEditorNode;
    }

    @Override
    protected CustomGraphModelImpl createGraphModel() {
        return new AnimStateMachineGraphModel(this);
    }

    @Override
    public List<TypeHandle> getSupportTypes() {
        AnimTypeHandles.init();
        return List.of(AnimTypeHandles.TRANSITION);
    }

    /** State bodies (ANIMGRAPH) and transition rules nest below a state machine — the
     *  deserialization gate must accept both or they vanish on reload/undo. */
    @Override
    public boolean acceptsSubgraphGraph(Graph other) {
        return other instanceof AnimGraph || other instanceof TransitionRuleGraph;
    }

    public void restoreFixedNodesAfterDeserialize() {
        ensureFixedEntry();
    }

    private void ensureFixedEntry() {
        boolean present = graphModel.getNodeModels().stream()
                .anyMatch(model -> model instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof EntryEditorNode);
        if (!present) {
            var data = new GraphNodeCreationData(graphModel, new Vector2f(-260, 0), SpawnFlags.DEFAULT, null);
            CustomGraphModelImpl.createNodeFromData(data, EntryEditorNode.class);
        }
    }
}

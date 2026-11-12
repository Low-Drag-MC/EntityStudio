package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleResultEditorNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphLogger;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.GraphCommands;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.IGraphCommand;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.GraphNodeCreationData;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.GraphElementModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

/**
 * A transition-rule graph (TRANSITION_RULE, design doc 06 §6.2): a boolean expression island
 * ending in the fixed {@link RuleResultEditorNode}. Lives nested inside a state machine
 * graph's transition wires; dived into by double-clicking the transition.
 */
public class TransitionRuleGraph extends Graph {

    public static final GraphNodeRegistry NODE_REGISTRY = GraphNodeRegistry.create(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "transition_rule"), TransitionRuleGraph.class);

    public TransitionRuleGraph() {
        this(true);
    }

    public TransitionRuleGraph(boolean initialize) {
        AnimTypeHandles.init();
        if (initialize) {
            ensureFixedResult();
        }
    }

    @Override
    public List<Class<? extends Node>> getSupportNodes() {
        return NODE_REGISTRY.getNodeClasses();
    }

    @Override
    protected CustomGraphModelImpl createGraphModel() {
        return new AnimGraphModel(this);
    }

    /**
     * The transition's <b>blend profile</b> is an option on this graph's Result node, so this is
     * where "that table is not on the rig" belongs — see {@link RigValidation}.
     *
     * <p>⚠️ Not inherited from {@code AnimGraph}: a rule graph is a boolean island, not a pose graph,
     * and it does not compile on its own. This is the only check it has.
     */
    @Override
    public void onGraphChanged(GraphLogger logger) {
        super.onGraphChanged(logger);
        RigValidation.report(graphModel, logger);
    }

    @Override
    public List<TypeHandle> getSupportTypes() {
        AnimTypeHandles.init();
        return List.of(TypeHandles.FLOAT, TypeHandles.INT, TypeHandles.BOOL);
    }

    public void restoreFixedNodesAfterDeserialize() {
        ensureFixedResult();
    }

    /** The fixed Result node is spawn/delete-protected like AnimGraph's Output Pose. */
    private void ensureFixedResult() {
        boolean present = graphModel.getNodeModels().stream()
                .anyMatch(model ->
                        model instanceof ICustomNodeModel custom && custom.getNode() instanceof RuleResultEditorNode);
        if (!present) {
            var data = new GraphNodeCreationData(graphModel, new Vector2f(260, 0), SpawnFlags.DEFAULT, null);
            CustomGraphModelImpl.createNodeFromData(data, RuleResultEditorNode.class);
        }
    }

    @Override
    public List<Class<? extends Node>> getLibrarySupportNodes() {
        return super.getLibrarySupportNodes().stream()
                .filter(node -> node != RuleResultEditorNode.class)
                .toList();
    }

    /** Type-matched, not reference-matched — see {@link AnimGraph#canExecuteCommand}. */
    @Override
    public boolean canExecuteCommand(IGraphCommand command) {
        if (command instanceof GraphCommands.DeleteElementsCommand delete) {
            return delete.elementsToDelete.stream().noneMatch(TransitionRuleGraph::isFixedNode);
        }
        return super.canExecuteCommand(command);
    }

    public static boolean isFixedNode(GraphElementModel model) {
        return model instanceof ICustomNodeModel custom && custom.getNode() instanceof RuleResultEditorNode;
    }

    /** State machines nest ANIMGRAPH bodies; rule graphs accept nothing below them. */
    @Override
    public boolean acceptsSubgraphGraph(Graph other) {
        return false;
    }
}

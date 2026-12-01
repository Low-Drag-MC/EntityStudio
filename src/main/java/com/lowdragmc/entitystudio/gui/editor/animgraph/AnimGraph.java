package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileMessage;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayerInputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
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
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The pose data-flow graph (ANIMGRAPH, design doc 06): an Animation Blueprint's Main Anim Graph and the body of every
 * state. Fixed root: exactly one {@link OutputPoseEditorNode}, ensured on creation and again after deserialization.
 */
public class AnimGraph extends Graph implements BlueprintOwned {

    public static final GraphNodeRegistry NODE_REGISTRY = GraphNodeRegistry.create(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "anim_graph"), AnimGraph.class);

    public AnimGraph() {
        this(true);
    }

    /** {@code initialize=false} is the deserialization path — fixed nodes are restored after the load. */
    public AnimGraph(boolean initialize) {
        AnimTypeHandles.init();
        if (initialize) {
            ensureFixedOutput();
        }
    }

    /**
     * Set on the blueprint's root pose graphs only (Main Anim Graph and each layer's body). Nested state bodies must
     * not validate standalone: their variable references resolve against the blueprint's table.
     */
    @Nullable
    private AnimationBlueprint blueprint;

    @Override
    @Nullable
    public AnimationBlueprint blueprint() {
        return blueprint;
    }

    /**
     * Called by {@link com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint} for its Main Anim Graph
     * and for every layer it adds.
     */
    @Override
    public void attachBlueprint(AnimationBlueprint blueprint) {
        this.blueprint = blueprint;
    }

    /**
     * Live validation: every edit re-runs the front-end and core compiler and shows the report in the graph editor's
     * diagnostics bar (design doc 07 §3.4).
     */
    @Override
    public void onGraphChanged(GraphLogger logger) {
        super.onGraphChanged(logger);
        if (blueprint == null) {
            return;
        }
        try {
            var ir = AnimGraphFrontend.translate(blueprint);
            var result = AnimGraphCompiler.compile(ir);
            boolean isMain = blueprint.mainGraph() == this;
            int elsewhere = 0;
            for (var message : result.report().messages()) {
                // One compile covers the whole document but each graph has its own bar: show a message
                // where its node lives, with the Main Anim Graph as the catch-all for document-level ones.
                // Otherwise every layer tab would repeat every other tab's errors, unattributed.
                if (message.node() != null && !owns(message.node())) {
                    if (isMain && message.severity() == CompileMessage.Severity.ERROR) {
                        elsewhere++;
                    }
                    continue;
                }
                if (message.node() == null && !isMain) {
                    continue;
                }
                var context = message.node() == null ? null : graphModel.getModel(message.node());
                var text = Component.literal(message.text());
                if (message.severity() == CompileMessage.Severity.ERROR) {
                    logger.error(text, context);
                } else {
                    logger.warning(text, context);
                }
            }
            // the compiler never sees a skeleton, so "this bone is not on the rig" is a second pass
            RigValidation.report(graphModel, logger);
            if (elsewhere > 0) {
                // Routing each message to its own graph leaves the Main graph looking clean while the
                // blueprint is broken in a tab the author may not have open, so say the count here.
                logger.error(Component.translatable("es.abp.errors_in_layers", elsewhere));
            }
        } catch (Exception e) {
            logger.error(Component.literal("front-end translation failed: " + e));
        }
    }

    /** Whether that element lives in this graph or any of its nested subgraphs. */
    private boolean owns(UUID uid) {
        return owns(graphModel, uid);
    }

    private static boolean owns(GraphModel model, UUID uid) {
        // getModel is per-model, so the dive levels have to be walked explicitly — a state body's
        // node is still "in" the graph the author is looking at
        if (model.getModel(uid) != null) {
            return true;
        }
        var nested = model.getLocalSubGraphs();
        if (nested != null) {
            for (var subGraph : nested) {
                if (owns(subGraph, uid)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Input Pose is among them wherever this graph sits, so a state's body inside a layer can load one: which graph a
     * body is nested in is not known yet while it is being read. The Add Node library is what keeps it to layers.
     */
    @Override
    public List<Class<? extends Node>> getSupportNodes() {
        List<Class<? extends Node>> nodes = new ArrayList<>(NODE_REGISTRY.getNodeClasses());
        if (!nodes.contains(LayerInputPoseEditorNode.class)) {
            nodes.add(LayerInputPoseEditorNode.class);
        }
        return nodes;
    }

    /**
     * Output Pose is created automatically and exactly once — keep it out of the Add Node library. Input Pose is
     * offered only inside an animation layer: its body and every graph nested in it, a state machine's states included.
     */
    @Override
    public List<Class<? extends Node>> getLibrarySupportNodes() {
        boolean inLayer = isInsideLayer();
        return super.getLibrarySupportNodes().stream()
                .filter(node -> node != OutputPoseEditorNode.class)
                .filter(node -> inLayer || node != LayerInputPoseEditorNode.class)
                .toList();
    }

    /** Whether this graph is a layer's body or nested somewhere inside one. */
    public boolean isInsideLayer() {
        GraphModel model = graphModel;
        while (model != null) {
            if (model instanceof CustomGraphModelImpl custom && custom.getGraph() instanceof AnimLayerGraph) {
                return true;
            }
            model = model.getParentGraph();
        }
        return false;
    }

    /**
     * Delete protection matches on the node type, never on a cached model reference:
     * {@code GraphModel.deserializeAdditionalNBT} rebuilds every node as a new instance, so a reference captured at
     * construction goes stale once the graph is loaded or restored from an undo snapshot, and an identity check against
     * it silently protects nothing.
     */
    @Override
    public boolean canExecuteCommand(IGraphCommand command) {
        if (command instanceof GraphCommands.DeleteElementsCommand delete) {
            return delete.elementsToDelete.stream().noneMatch(AnimGraph::isFixedNode);
        }
        return super.canExecuteCommand(command);
    }

    public static boolean isFixedNode(GraphElementModel model) {
        return model instanceof ICustomNodeModel custom && custom.getNode() instanceof OutputPoseEditorNode;
    }

    @Override
    protected CustomGraphModelImpl createGraphModel() {
        return new AnimGraphModel(this);
    }

    @Override
    public List<TypeHandle> getSupportTypes() {
        AnimTypeHandles.init();
        return List.of(TypeHandles.FLOAT, TypeHandles.INT, TypeHandles.BOOL, AnimTypeHandles.POSE_LOCAL);
    }

    /**
     * Cross-type LOCAL subgraphs must be opted into: deserialization re-instantiates them through this gate
     * ({@code CustomGraphModelImpl.createLocalSubgraphInstance}), and without it an undo restore or reload silently
     * drops every nested state machine.
     */
    @Override
    public boolean acceptsSubgraphGraph(Graph other) {
        return other instanceof AnimStateMachineGraph;
    }

    public void restoreFixedNodesAfterDeserialize() {
        ensureFixedOutput();
    }

    private void ensureFixedOutput() {
        if (findTopLevelNode(OutputPoseEditorNode.class) == null) {
            createNode(OutputPoseEditorNode.class, 260, 0);
        }
    }

    protected NodeModel createNode(Class<? extends Node> nodeClass, float x, float y) {
        var data = new GraphNodeCreationData(graphModel, new Vector2f(x, y), SpawnFlags.DEFAULT, null);
        return (NodeModel) CustomGraphModelImpl.createNodeFromData(data, nodeClass);
    }

    protected NodeModel findTopLevelNode(Class<? extends Node> nodeClass) {
        return graphModel.getNodeModels().stream()
                .filter(NodeModel.class::isInstance)
                .map(NodeModel.class::cast)
                .filter(model -> model instanceof ICustomNodeModel custom && nodeClass.isInstance(custom.getNode()))
                .findFirst()
                .orElse(null);
    }
}

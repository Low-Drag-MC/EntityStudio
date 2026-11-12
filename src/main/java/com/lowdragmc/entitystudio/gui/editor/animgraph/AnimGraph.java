package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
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
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

/**
 * The pose data-flow graph (ANIMGRAPH, design doc 06) — an Animation Blueprint's Main Anim
 * Graph and the body of every state. Fixed root: exactly one {@link OutputPoseEditorNode},
 * ensured on creation and re-ensured after deserialization.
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

    /** Set on the blueprint's Main Anim Graph only — nested state bodies must not validate
     *  standalone (their variable references resolve against the blueprint's table). */
    @org.jetbrains.annotations.Nullable
    private com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint blueprint;

    /** Called by {@link com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint}'s
     *  constructor — this graph is that document's Main Anim Graph. */
    @Override
    @org.jetbrains.annotations.Nullable
    public com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint blueprint() {
        return blueprint;
    }

    @Override
    public void attachBlueprint(com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint blueprint) {
        this.blueprint = blueprint;
    }

    /** Live validation: every edit re-runs the front-end + core compiler and surfaces the
     *  report in the graph editor's bottom diagnostics bar (design doc 07 §3.4). */
    @Override
    public void onGraphChanged(com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphLogger logger) {
        super.onGraphChanged(logger);
        if (blueprint == null) {
            return;
        }
        try {
            var ir = AnimGraphFrontend.translate(blueprint);
            var result = com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler.compile(ir);
            boolean isMain = blueprint.mainGraph() == this;
            int elsewhere = 0;
            for (var message : result.report().messages()) {
                // One compile covers the whole document, but each graph has its own diagnostics
                // bar: show a message where its node lives, and let the Main Anim Graph be the
                // catch-all for the document-level ones ("graph has no Output Pose node"). Without
                // this every layer tab would repeat every other tab's errors, unattributed.
                if (message.node() != null && !owns(message.node())) {
                    if (isMain
                            && message.severity()
                                    == com.lowdragmc.entitystudio.core.animgraph.compile.CompileMessage.Severity
                                            .ERROR) {
                        elsewhere++;
                    }
                    continue;
                }
                if (message.node() == null && !isMain) {
                    continue;
                }
                var context = message.node() == null ? null : graphModel.getModel(message.node());
                var text = net.minecraft.network.chat.Component.literal(message.text());
                if (message.severity()
                        == com.lowdragmc.entitystudio.core.animgraph.compile.CompileMessage.Severity.ERROR) {
                    logger.error(text, context);
                } else {
                    logger.warning(text, context);
                }
            }
            // the compiler never sees a skeleton, so "this bone is not on the rig" is a second pass
            RigValidation.report(graphModel, logger);
            if (elsewhere > 0) {
                // The document does not compile and the reason is in a tab the author may not have
                // open. Routing each message to the graph that owns it stops the tabs repeating
                // each other, but on its own it also means the Main graph looks clean while the
                // blueprint is broken — so say the count here, and where to look.
                logger.error(net.minecraft.network.chat.Component.translatable("es.abp.errors_in_layers", elsewhere));
            }
        } catch (Exception e) {
            logger.error(net.minecraft.network.chat.Component.literal("front-end translation failed: " + e));
        }
    }

    /** Whether that element lives in this graph or any of its nested subgraphs. */
    private boolean owns(java.util.UUID uid) {
        return owns(graphModel, uid);
    }

    private static boolean owns(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel model, java.util.UUID uid) {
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

    @Override
    public List<Class<? extends Node>> getSupportNodes() {
        return NODE_REGISTRY.getNodeClasses();
    }

    /** Output Pose is created automatically and exactly once — keep it out of the Add Node library. */
    @Override
    public List<Class<? extends Node>> getLibrarySupportNodes() {
        return super.getLibrarySupportNodes().stream()
                .filter(node -> node != OutputPoseEditorNode.class)
                .toList();
    }

    /**
     * Delete protection matches on the node TYPE, never on a cached model reference:
     * {@code GraphModel.deserializeAdditionalNBT} clears {@code nodeModels} and rebuilds every
     * node as a new instance, so any reference captured at construction goes stale the moment the
     * graph is loaded from an asset OR restored from an undo snapshot — and an identity check
     * against a stale orphan silently protects nothing.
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
     * Cross-type LOCAL subgraphs must be opted into — deserialization re-instantiates them
     * through this gate ({@code CustomGraphModelImpl.createLocalSubgraphInstance}); without it
     * an undo snapshot restore or reload silently drops every nested state machine.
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

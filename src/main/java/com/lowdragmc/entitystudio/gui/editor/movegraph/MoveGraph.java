package com.lowdragmc.entitystudio.gui.editor.movegraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileMessage;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileReport;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.movegraph.nodes.MoveResultEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.resource.MoveGraphResource;
import com.lowdragmc.entitystudio.runtime.asset.MoveGraphAssetCompiler;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphLogger;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.GraphCommands;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.IGraphCommand;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.ImportExternalSubgraphCommand;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.GraphNodeCreationData;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.GraphElementModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * A movement graph: what a body's movement does, drawn. Unreal's {@code ULayeredMoveLogic}, which is
 * {@code Blueprintable} for exactly this.
 *
 * <p>A pure value graph, and not as a simplification: no execution flow, no Delay, no RPC, no effect, nothing that
 * touches the world. It is evaluated inside {@code MoveSolver.step}, whose contract is "a pure function of its
 * arguments: no clock, no world, no RNG, no static mutable state", because client prediction restores a snapshot and
 * replays the inputs since. Each of those exclusions is a way a replay could reach a different answer than the
 * original run.
 *
 * <p>So the vocabulary is deliberately small: the readings off {@code MoveGraphContext}, the graph's own variables,
 * arithmetic, and the result nodes ({@code MoveResultEditorNodes}). The nearest thing in this project is a transition
 * rule, a pure bool for the same reason; this is that, for a vector.
 *
 * <p>One graph, three programs ({@code MoveGraphCompiler}): the {@code Proposed Move} node and the {@code Set State}
 * nodes become {@code GenerateMove}, the {@code Initial State} nodes {@code OnStart}, and an {@code Is Finished} node
 * {@code IsFinished}.
 */
public class MoveGraph extends Graph {

    public static final GraphNodeRegistry NODE_REGISTRY = GraphNodeRegistry.create(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "move_graph"), MoveGraph.class);

    /** The IR's {@code graphType} for one of these. */
    public static final String IR_TYPE = "move_graph";

    public MoveGraph() {
        this(true);
    }

    public MoveGraph(boolean initialize) {
        AnimTypeHandles.init();
        if (initialize) {
            ensureFixedProposal();
        }
    }

    /** What the last check said of each node, the worse of what it said where it said two things. */
    private Map<UUID, CompileMessage> problems = Map.of();

    /** What the last check said of a node, for the canvas to mark ({@link MoveGraphView}); null when nothing. */
    @Nullable
    public CompileMessage problemAt(UUID node) {
        return problems.get(node);
    }

    /**
     * Compiles the graph as the game will on every edit, and says what is wrong in the editor's diagnostics bar, as an
     * Animation Blueprint's graphs do; otherwise a graph that does not compile was only a line in the log the first
     * time a move was queued with it.
     */
    @Override
    public void onGraphChanged(GraphLogger logger) {
        super.onGraphChanged(logger);
        CompileReport report = new CompileReport();
        try {
            IRGraph ir = AnimGraphFrontend.translateStandalone(graphModel, IR_TYPE);
            MoveGraphAssetCompiler.compile("", ir, MoveGraphResource.variablesOf(this, ir), report);
        } catch (RuntimeException e) {
            problems = Map.of();
            logger.error(Component.literal("front-end translation failed: " + e));
            return;
        }
        Map<UUID, CompileMessage> marked = new HashMap<>();
        for (CompileMessage message : report.messages()) {
            boolean error = message.severity() == CompileMessage.Severity.ERROR;
            Object context = message.node() == null ? null : graphModel.getModel(message.node());
            if (context != null) {
                marked.merge(
                        message.node(),
                        message,
                        (was, now) -> was.severity() == CompileMessage.Severity.ERROR ? was : now);
            }
            Component text = Component.literal(message.text());
            if (error) {
                logger.error(text, context);
            } else {
                logger.warning(text, context);
            }
        }
        problems = marked;
    }

    @Override
    public List<Class<? extends Node>> getSupportNodes() {
        return NODE_REGISTRY.getNodeClasses();
    }

    @Override
    protected CustomGraphModelImpl createGraphModel() {
        return new CustomGraphModelImpl(this);
    }

    /**
     * Numbers, bools and vectors, and nothing else: no pose, montage or object reference, because the machine this
     * compiles to runs on floats ({@code ExprProgram}). Stating the list here keeps a wire of the wrong kind from
     * being drawable in the first place, rather than becoming a compile error after the fact.
     */
    @Override
    public List<TypeHandle> getSupportTypes() {
        AnimTypeHandles.init();
        return List.of(TypeHandles.FLOAT, TypeHandles.INT, TypeHandles.BOOL, AnimTypeHandles.VECTOR);
    }

    public void restoreFixedNodesAfterDeserialize() {
        ensureFixedProposal();
    }

    /**
     * The Proposed Move node is fixed, like {@code AnimGraph}'s Output Pose and a rule graph's
     * Result: a movement graph that proposes nothing is not a movement graph, and the compiler
     * refuses one — better that the node cannot be deleted than that the refusal is a surprise.
     */
    private void ensureFixedProposal() {
        boolean present = graphModel.getNodeModels().stream()
                .anyMatch(model -> model instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof MoveResultEditorNodes.Proposed);
        if (!present) {
            var data = new GraphNodeCreationData(graphModel, new Vector2f(360, 0), SpawnFlags.DEFAULT, null);
            CustomGraphModelImpl.createNodeFromData(data, MoveResultEditorNodes.Proposed.class);
        }
    }

    @Override
    public List<Class<? extends Node>> getLibrarySupportNodes() {
        return super.getLibrarySupportNodes().stream()
                .filter(node -> node != MoveResultEditorNodes.Proposed.class)
                .toList();
    }

    @Override
    public boolean canExecuteCommand(IGraphCommand command) {
        if (command instanceof GraphCommands.DeleteElementsCommand delete) {
            return delete.elementsToDelete.stream().noneMatch(MoveGraph::isFixedNode);
        }
        // a move graph dropped on the canvas: the toolkit imports one of the same resource as a subgraph unasked
        if (command instanceof ImportExternalSubgraphCommand) {
            return false;
        }
        return super.canExecuteCommand(command);
    }

    public static boolean isFixedNode(GraphElementModel model) {
        return model instanceof ICustomNodeModel custom && custom.getNode() instanceof MoveResultEditorNodes.Proposed;
    }

    /** Nothing nests below a movement graph — it is one expression island, like a rule. */
    @Override
    public boolean acceptsSubgraphGraph(Graph other) {
        return false;
    }
}

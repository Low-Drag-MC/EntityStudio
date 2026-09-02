package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles;
import com.lowdragmc.kilagraph.blueprint.BlueprintGraph;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.EntryNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.graph.exec.GraphExecutor;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.GraphNodeCreationData;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.GraphElementModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The blueprint's <b>Event Graph</b> — Unreal's {@code Blueprint Update Animation}: it runs once per
 * update, before the pose graph, and works out the variables that graph reads.
 *
 * <p><b>It is a KilaGraph blueprint.</b> EntityStudio used to compile this graph to a flat program
 * of its own; it now hands the whole thing to KilaGraph's interpreter, which after its execution
 * layer was rebuilt costs about 21ns a node with no per-run allocation. What that buys is the part
 * that was never going to be worth writing twice: around sixty arithmetic, comparison, logic and
 * control-flow nodes, plus strings, lists, maps, loops and read-only world access, a node library
 * UI, and a third-party extension point that already has documentation plumbing. What ES keeps is
 * everything animation-shaped — see {@link EsEventNodes}.
 *
 * <p><b>Not a subclass of {@link BlueprintGraph}.</b> LDLib2 matches {@code graphTypes} by exact
 * class identity, so subclassing would inherit none of KilaGraph's nodes anyway; and declaring ES's
 * own nodes against {@code BlueprintGraph} would push them into every other blueprint editor in the
 * game. Composing the two node lists here is both the working option and the polite one.
 *
 * <p><b>Variables are not declared here.</b> {@link #getVariableSupportTypes} is empty and the
 * editor builds no blackboard panel, because the ABP variable table is the single source
 * (design doc README, "framework Blackboard retired"). KilaGraph's {@code SetVarNode} is filtered
 * out of the library for the same reason: it writes to a {@code Map<String, Object>} that nothing
 * downstream reads.
 */
public class EsEventGraph extends Graph {

    public static final GraphNodeRegistry NODE_REGISTRY = GraphNodeRegistry.create(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "event_graph"), EsEventGraph.class);


    /** Only ever asked for its type list; building one costs a bare graph model and nothing else. */
    private static final BlueprintGraph BLUEPRINT_TYPES = new BlueprintGraph();

    /**
     * How this graph answers "what type is the variable called X" — supplied by whoever owns the
     * variable table. The editor points it at the open ABP document; a running entity points it at
     * the compiled parameter table. Null in a bare graph, which is why every caller tolerates null.
     */
    @Nullable
    private Function<String, VarType> variableTypes;

    /**
     * No fixed entry.
     *
     * <p>This is the constructor LDLib2 reaches for reflectively, and it uses it for <b>local
     * subgraphs</b> — which are entered from their parent and have no start of their own. Injecting
     * one there put a stray, undeletable Entry node inside every function an author wrote. The
     * document root asks for the entry explicitly ({@code new EsEventGraph(true)}), and a graph
     * loaded from an asset gets it back through {@link #restoreFixedNodesAfterDeserialize}.
     */
    public EsEventGraph() {
        this(false);
    }

    public EsEventGraph(boolean initialize) {
        EsTypeHandles.init();
        // Before any document is read: a blueprint naming a type nothing registered gets a numeric
        // placeholder of the recorded width, and for a reference that width is zero — so the
        // variable would come back as a nameless zero-wide number instead of a mover.
        com.lowdragmc.entitystudio.runtime.animation.EsVarTypes.init();
        EsEventNodes.init();
        if (initialize) {
            ensureFixedEntry();
        }
    }

    /** Points the graph's pin typing at a variable table. */
    public void setVariableTypes(@Nullable Function<String, VarType> variableTypes) {
        this.variableTypes = variableTypes;
    }

    /**
     * The declared type of a variable, as seen from a node placed anywhere in this graph.
     *
     * <p><b>Climbs to the root.</b> Only the root graph is pointed at a variable table; a local
     * subgraph is its own {@code EsEventGraph} instance built reflectively by LDLib2, so a node
     * inside a function would otherwise find no table and type every pin Float. A Vector3 variable
     * read inside a function would then arrive as one component, with a wire that still looks
     * connected — the same failure shape as binding the table after deserialisation.
     *
     * <p>The same walk the pose graph's variable nodes do ({@code AnimEditorNode.blueprint()}).
     */
    @Nullable
    public static VarType declaredTypeOf(Node node, String varName) {
        if (varName == null || varName.isEmpty() || node.getNodeModel() == null) {
            return null;
        }
        var graphModel = node.getNodeModel().getGraphModel();
        while (graphModel != null) {
            if (graphModel instanceof CustomGraphModelImpl custom
                    && custom.getGraph() instanceof EsEventGraph eventGraph
                    && eventGraph.variableTypes != null) {
                return eventGraph.variableTypes.apply(varName);
            }
            graphModel = graphModel.getParentGraph();
        }
        return null;
    }

    /**
     * Drops the memoised outputs of every {@code Get} of this variable, so a statement later in the
     * same run reads what an earlier statement wrote.
     *
     * <p>A pulled port keeps its value for the whole generation, which is exactly right for a pure
     * data graph and exactly wrong across an assignment. The alternative — telling authors that
     * order matters except when it doesn't — is the kind of rule that turns into a debugging
     * session with a coin.
     */
    static void invalidateReadersOf(GraphExecutor executor, String varName) {
        if (!(executor.getGraph() instanceof EsEventGraph graph)) {
            return;
        }
        for (NodeModel reader : graph.readersOf(varName)) {
            // outputs, NOT the node's memory: invalidateNode also drops nodeState, which is where
            // a damped value, a previous-frame edge, a Cache and a loop counter keep everything they
            // know. Wiping that once per frame leaves them permanently at their first step.
            executor.invalidateNodeOutputs(reader);
        }
    }

    /**
     * The {@code Get} nodes reading one variable, indexed once per graph.
     *
     * <p>This used to walk every node model on every write. That is a scan per statement per entity
     * per frame — at a thousand characters it was one of the two things that made the Event Graph
     * cost ten times what the compiled one did. The graph is shared and structural, so the index is
     * built once and reused by every executor; it is dropped whenever the graph is redefined.
     */
    private List<NodeModel> readersOf(String varName) {
        Map<String, List<NodeModel>> index = readerIndex;
        if (index == null) {
            index = new HashMap<>();
            for (var model : graphModel.getNodeModels()) {
                if (model instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof EsEventNodes.GetVariable getter
                        && model instanceof NodeModel nodeModel) {
                    index.computeIfAbsent(getter.variableName(), k -> new ArrayList<>())
                            .addAll(withDownstream(nodeModel));
                }
            }
            readerIndex = index;
        }
        return index.getOrDefault(varName, List.of());
    }

    /**
     * A node and everything that pulls from it, transitively.
     *
     * <p><b>Why the whole closure and not just the reader.</b> {@code invalidateNode} clears one
     * node's own output slots, and a pulled slot is valid for the whole generation — so a pure node
     * sitting between the {@code Get} and its consumer keeps handing out the value it computed
     * before the write. {@code Get(Echo) -> Add -> Set(Speed)} would read the pre-write value with
     * no error anywhere, and the only shape a single-node invalidation rescues is a {@code Get}
     * wired straight into the {@code Set} — which is exactly the shape the first version of the
     * test used, so the test could not fail.
     *
     * <p>Computed once with the index, because it is a property of the graph, not of a run.
     */
    private List<NodeModel> withDownstream(NodeModel start) {
        List<NodeModel> ordered = new ArrayList<>();
        java.util.Set<NodeModel> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        java.util.ArrayDeque<NodeModel> pending = new java.util.ArrayDeque<>();
        pending.add(start);
        seen.add(start);
        while (!pending.isEmpty()) {
            NodeModel at = pending.poll();
            ordered.add(at);
            for (var wire : graphModel.getWireModels()) {
                if (wire.getFromPort() == null || wire.getToPort() == null
                        || wire.getFromPort().getNodeModel() != at) {
                    continue;
                }
                // Exec wires carry no value, so nothing downstream of one was memoised through it —
                // and following them would drag the whole rest of the statement chain in, loops and
                // caches included. This used to be a comment with no code under it.
                if (com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.EXECUTION_FLOW
                        .equals(wire.getFromPort().getDataTypeHandle())) {
                    continue;
                }
                if (wire.getToPort().getNodeModel() instanceof NodeModel next && seen.add(next)) {
                    // A node that remembers is not a pure function of its inputs: it steps ONCE per
                    // update, at the moment it is pulled. Dropping its cached output would make the
                    // end-of-run sweep run it a second time in the same frame — a curve that
                    // converges to the right value along the wrong path, which is invisible unless
                    // something samples mid-flight. So it is skipped entirely, not just walked past.
                    if (isStateful(next)) {
                        continue;
                    }
                    pending.add(next);
                }
            }
        }
        return ordered;
    }

    /** Built lazily, dropped when the graph changes shape. */
    @Nullable
    private volatile Map<String, List<NodeModel>> readerIndex;

    /**
     * One notify entry — {@code On Anim Notify}, or a state's begin / tick / end: where to start,
     * which phase and which name it listens for, and what has to be forgotten before it runs.
     *
     * @param dataClosure the handler plus every pure node its {@code name}/{@code args} pins feed,
     *                    transitively. A pulled port keeps its value for the whole generation, so
     *                    without this the second notify of a frame would read the first one's id
     *                    through any node sitting between them — the same trap {@link
     *                    #withDownstream} was written for on the assignment side.
     */
    record NotifyHandler(NodeModel node, String filter,
                         com.lowdragmc.entitystudio.core.notify.NotifyPhase phase,
                         List<NodeModel> dataClosure) {
    }

    /**
     * The graph's notify handlers, indexed once.
     *
     * <p>Same reasoning as {@link #readersOf}: this is a property of the graph, the graph is shared
     * across a crowd, and walking every node model per notify per entity is how a footstep gets
     * expensive.
     */
    List<NotifyHandler> notifyHandlers() {
        var cached = notifyHandlers;
        if (cached == null) {
            List<NotifyHandler> found = new ArrayList<>();
            for (var model : graphModel.getNodeModels()) {
                if (model instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof EsEventNodes.NotifyEntry handler
                        && model instanceof NodeModel nodeModel) {
                    found.add(new NotifyHandler(nodeModel, handler.notifyFilter(), handler.phase(),
                            withDownstream(nodeModel)));
                }
            }
            cached = List.copyOf(found);
            notifyHandlers = cached;
        }
        return cached;
    }

    @Nullable
    private volatile List<NotifyHandler> notifyHandlers;

    /**
     * Redefines every node so its pins follow the current variable table.
     *
     * <p><b>Twice.</b> A wire is reconciled as each end is redefined, so when both ends retype the
     * first pass sees one new type against one old one, parks the wire on a conflict marker, and
     * nothing looks again. The second pass runs with both ends already correct and revives it.
     * Redefining is idempotent, so the extra pass costs only time. (The same dance
     * {@code AnimationBlueprint.refreshVariableTypedNodes} does for the pose graph — and for the
     * same reason: without it a Get→Set pair on one variable is exactly the shape that strands.)
     */
    public void refreshVariableTypedNodes() {
        readerIndex = null;   // names and node sets both move when nodes are redefined
        statefulOutputs = null;
        notifyHandlers = null;
        for (int pass = 0; pass < 2; pass++) {
            redefine(graphModel);
        }
    }

    /**
     * Redefines a model and every local subgraph under it.
     *
     * <p><b>The recursion is not optional.</b> LDLib2 deserialises a local subgraph and only then
     * attaches it to its parent, so while the nodes inside were being defined there was no parent to
     * climb to and no variable table to ask — every Get and Set in a function typed itself Float. A
     * Vector3 read inside one then arrived as its first component, over a wire that still looked
     * connected. Redefining after the tree is assembled is what gives them their real types.
     */
    private static void redefine(CustomGraphModelImpl model) {
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel) {
                nodeModel.defineNode();
            }
        }
        var nested = model.getLocalSubGraphs();
        if (nested != null) {
            for (var sub : nested) {
                if (sub instanceof CustomGraphModelImpl custom) {
                    redefine(custom);
                }
            }
        }
    }

    /**
     * The output ports of every node that remembers something between updates.
     *
     * <p>Evaluation is pull-based, so a node hanging off a branch that is not taken never runs and
     * its memory does not advance. For a damped value or a previous-frame edge that is wrong in a
     * way the name denies: land after two seconds airborne and {@code Previous Value} hands back the
     * value from two seconds ago, so every "did it just change" test downstream misfires. Pulling
     * them once at the end of each run makes the memory track time, which is what they promise.
     */
    java.util.List<com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel> statefulOutputs() {
        var cached = statefulOutputs;
        if (cached == null) {
            cached = new ArrayList<>();
            for (var model : graphModel.getNodeModels()) {
                if (model instanceof ICustomNodeModel custom
                        && (custom.getNode() instanceof EsEventNodes.InterpTo
                            || custom.getNode() instanceof EsEventNodes.PreviousValue)
                        && model instanceof NodeModel nodeModel) {
                    var port = nodeModel.getOutputsById().get("out");
                    if (port != null) {
                        cached.add(port);
                    }
                }
            }
            statefulOutputs = cached;
        }
        return cached;
    }

    @Nullable
    private volatile java.util.List<com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel> statefulOutputs;

    private static boolean isStateful(NodeModel model) {
        return model instanceof ICustomNodeModel custom
                && (custom.getNode() instanceof EsEventNodes.InterpTo
                    || custom.getNode() instanceof EsEventNodes.PreviousValue);
    }

    /** "Where does this start" is not something an author should be able to delete. */
    public void restoreFixedNodesAfterDeserialize() {
        ensureFixedEntry();
    }

    private void ensureFixedEntry() {
        boolean present = graphModel.getNodeModels().stream()
                .anyMatch(model -> model instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof EsEventNodes.Entry);
        if (!present) {
            var data = new GraphNodeCreationData(graphModel, new Vector2f(-260, 0), SpawnFlags.DEFAULT, null);
            CustomGraphModelImpl.createNodeFromData(data, EsEventNodes.Entry.class);
        }
    }

    public static boolean isFixedNode(GraphElementModel model) {
        return model instanceof ICustomNodeModel custom
                && custom.getNode() instanceof EsEventNodes.Entry;
    }

    /** The entry node to hand {@code GraphExecutor.executeFrom}, or null in a graph without one. */
    @Nullable
    public NodeModel entryNode() {
        for (var model : graphModel.getNodeModels()) {
            if (model instanceof ICustomNodeModel custom && custom.getNode() instanceof EsEventNodes.Entry
                    && model instanceof NodeModel nodeModel) {
                return nodeModel;
            }
        }
        return null;
    }

    /**
     * ES's own nodes plus KilaGraph's blueprint library.
     *
     * <p>Also the deserialisation whitelist: LDLib2 resolves a saved node by fully-qualified class
     * name against this list and <b>silently drops</b> anything missing, so a class that can appear
     * in a saved graph has to appear here even if it is hidden from the library panel.
     */
    @Override
    public List<Class<? extends Node>> getSupportNodes() {
        List<Class<? extends Node>> cached = supportNodes;
        if (cached == null) {
            List<Class<? extends Node>> nodes = new ArrayList<>(NODE_REGISTRY.getNodeClasses());
            for (Class<? extends Node> kilaNode : BlueprintGraph.NODE_REGISTRY.getNodeClasses()) {
                if (kilaNode != SetVarNode.class) {
                    nodes.add(kilaNode);
                }
            }
            cached = List.copyOf(nodes);
            supportNodes = cached;
        }
        return cached;
    }

    /**
     * Memoised because deserialisation asks for it <b>once per saved node</b> and then scans it
     * linearly, so rebuilding a ~160-entry list each time turns loading a graph into quadratic work
     * plus a list per node. Both registries are populated by the annotation scan at mod init and
     * never change afterwards.
     */
    @Nullable
    private volatile List<Class<? extends Node>> supportNodes;

    /** Hides the fixed entry and KilaGraph's own entry, which would be a second, silent start. */
    @Override
    public List<Class<? extends Node>> getLibrarySupportNodes() {
        return getSupportNodes().stream()
                .filter(node -> node != EsEventNodes.Entry.class)
                .filter(node -> node != EntryNode.class)
                .toList();
    }

    @Override
    public boolean canExecuteCommand(com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.IGraphCommand command) {
        if (command instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.GraphCommands
                .DeleteElementsCommand delete) {
            return delete.elementsToDelete.stream().noneMatch(EsEventGraph::isFixedNode);
        }
        return super.canExecuteCommand(command);
    }

    @Override
    protected CustomGraphModelImpl createGraphModel() {
        return new EsEventGraphModel(this);
    }

    /** KilaGraph's value types plus ES's vector — everything an Event Graph pin may carry. */
    @Override
    public List<TypeHandle> getSupportTypes() {
        EsTypeHandles.init();
        // Before any document is read: a blueprint naming a type nothing registered gets a numeric
        // placeholder of the recorded width, and for a reference that width is zero — so the
        // variable would come back as a nameless zero-wide number instead of a mover.
        com.lowdragmc.entitystudio.runtime.animation.EsVarTypes.init();
        List<TypeHandle> types = new ArrayList<>(BLUEPRINT_TYPES.getSupportTypes());
        types.add(EsTypeHandles.VECTOR);
        // Every registered reference type, so a pin carrying one is a type the graph admits to
        // supporting. Derived from the registry rather than listed: a mod's reference type has to
        // appear here for its own nodes to be wirable, and it cannot edit this method.
        for (com.lowdragmc.entitystudio.core.animgraph.ir.VarType type
                : com.lowdragmc.entitystudio.core.animgraph.ir.VarType.all()) {
            if (type.isReference()) {
                TypeHandle handle = EsTypeHandles.forVarType(type);
                if (!types.contains(handle)) {
                    types.add(handle);
                }
            }
        }
        return types;
    }

    /**
     * Empty on purpose: the ABP variable table is the only place a variable is declared.
     *
     * <p>LDLib2's blackboard would otherwise offer a second one, and two tables that can drift is
     * the shape of bug where the graph reads a variable the runtime has never heard of.
     */
    @Override
    public List<TypeHandle> getVariableSupportTypes() {
        return List.of();
    }

    /**
     * Subgraphs are functions: a named piece of derivation an author can reuse.
     *
     * <p>They work because {@link EsEvalEnvironment#createChild} carries the host down. Before that
     * seam existed on KilaGraph's side, every ES node inside one would have read zero with nothing
     * to say so, which is why this used to refuse them.
     */
    @Override
    public boolean acceptsSubgraphGraph(Graph other) {
        return other instanceof EsEventGraph;
    }
}

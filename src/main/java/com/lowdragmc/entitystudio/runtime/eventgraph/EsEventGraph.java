package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles;
import com.lowdragmc.entitystudio.runtime.animation.EsVarTypes;
import com.lowdragmc.entitystudio.runtime.script.*;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.BlueprintGraph;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.graph.core.IThreadSafeNode;
import com.lowdragmc.kilagraph.graph.exec.GraphExecutor;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.GraphCommands;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.IGraphCommand;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.GraphNodeCreationData;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.GraphElementModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The blueprint's Event Graph — Unreal's Animation Blueprint event graph: {@code Blueprint Update
 * Animation} runs once per update, before the pose graph, and works out the variables that graph reads; its other
 * entries run when the blueprint starts, after the pose is evaluated, on a notify, on an event it is bound to.
 *
 * <p>It is a script graph (doc 14 §8), as an ability's graph is: one library, one runner, every script's nodes —
 * waits, custom events, events bound, timers, every member — with the blueprint as the run's host (Unreal's
 * AnimInstance, whose latent actions and bound events are its own). What it adds is everything animation-shaped
 * ({@link EsEventNodes}); what it leaves out is a script's entries its host does not run ({@link #runsHere}) and
 * KilaGraph's {@code Set Variable}.
 *
 * <p>Variables are declared here: this graph's blackboard is the blueprint's variable table (doc 39 §6; see
 * {@link #getVariableSupportTypes} for the table it replaced). KilaGraph's {@code SetVarNode} stays out of the library
 * because an ABP variable's value lives in the {@code AnimGraphInstance}'s float block and {@code SetVarNode} writes
 * the store: reading is bridged ({@code EventGraphVariables}), writing is {@code EsEventNodes.SetVariable}.
 */
public class EsEventGraph extends EsScriptGraph {

    public static final GraphNodeRegistry NODE_REGISTRY = GraphNodeRegistry.create(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "event_graph"), EsEventGraph.class);

    /** Only ever asked for its type list; building one costs a bare graph model and nothing else. */
    private static final BlueprintGraph BLUEPRINT_TYPES = new BlueprintGraph();

    /**
     * How this graph answers "what type is the variable called X", supplied by whoever owns the variable table: the
     * open ABP document in the editor, the compiled parameter table for a running entity. Null in a bare graph, which
     * is why every caller tolerates null.
     */
    @Nullable
    private Function<String, VarType> variableTypes;

    /**
     * No fixed entry: LDLib2 builds local subgraphs through this constructor reflectively, and a subgraph is entered
     * from its parent with no start of its own — an entry here put a stray, undeletable Entry node inside every
     * function. The document root asks for one ({@code new EsEventGraph(true)}), and a graph loaded from an asset gets
     * it back through {@link #restoreFixedNodesAfterDeserialize}.
     */
    public EsEventGraph() {
        this(false);
    }

    public EsEventGraph(boolean initialize) {
        EsTypeHandles.init();
        // before any document is read: a blueprint naming a type nothing registered gets a numeric placeholder of the
        // recorded width, and for a reference that width is zero, so the variable would come back as a nameless
        // zero-wide number instead of a mover
        EsVarTypes.init();
        EsMovementTypeHandles.init();
        EsEventNodes.init();
        // the script members a blueprint reads — a mover's numbers, the maths — are the same nodes a script places
        MemberNodes.init();
        EsScriptTypeHandles.init();
        EsTagTypeHandles.init();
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
     * <p>Climbs to the root: only the root graph is pointed at a variable table, and a local subgraph is its own
     * {@code EsEventGraph} built reflectively by LDLib2, so a node inside a function would otherwise find no table and
     * type every pin Float — a Vector3 read there arriving as one component, over a wire that still looks connected.
     * The walk the pose graph's variable nodes do ({@code AnimEditorNode.blueprint()}).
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
     * A statement wrote {@code varName}. What reads it through ES's {@code Get} needs nothing: a pure node is worked
     * out again for each exec node that reads it (KilaGraph, as Unreal), so the next statement reads the write.
     *
     * <p>The other family of readers does need telling: a blackboard node reads KilaGraph's VariableStore rather than
     * the parameter block, so the write is republished there ({@link EventGraphVariables#refresh}).
     */
    static void variableWritten(GraphExecutor executor, String varName) {
        EsEvalEnvironment environment = EsEvalEnvironment.of(executor);
        var instance = environment == null ? null : environment.instance();
        if (instance != null) {
            EventGraphVariables.refresh(instance, environment.variables(), varName);
        }
    }

    /**
     * One notify entry — {@code On Anim Notify}, or a state's begin / tick / end: where to start, and which phase and
     * which name it listens for.
     */
    record NotifyHandler(NodeModel node, String filter, NotifyPhase phase) {}

    /**
     * The graph's notify handlers, indexed once: a property of the graph, which a crowd shares, and walking every node
     * model per notify per entity is how a footstep gets expensive.
     */
    List<NotifyHandler> notifyHandlers() {
        var cached = notifyHandlers;
        if (cached == null) {
            List<NotifyHandler> found = new ArrayList<>();
            for (var model : graphModel.getNodeModels()) {
                if (model instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof EsEventNodes.NotifyEntry handler
                        && model instanceof NodeModel nodeModel) {
                    found.add(new NotifyHandler(nodeModel, handler.notifyFilter(), handler.phase()));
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
     * <p>Twice: a wire is reconciled as each end is redefined, so when both ends retype, the first pass sees one new
     * type against one old one, parks the wire on a conflict marker, and nothing looks again; the second pass runs with
     * both ends correct and revives it. Redefining is idempotent, so the extra pass costs only time. The same as
     * {@code AnimationBlueprint.refreshVariableTypedNodes} does for the pose graph, for the same reason: a Get→Set pair
     * on one variable is exactly the shape that strands.
     */
    public void refreshVariableTypedNodes() {
        statefulOutputs = null;
        notifyHandlers = null;
        for (int pass = 0; pass < 2; pass++) {
            redefine(graphModel);
        }
    }

    /**
     * Redefines a model and every local subgraph under it.
     *
     * <p>The recursion is not optional: LDLib2 deserialises a local subgraph and only then attaches it to its parent,
     * so while the nodes inside were being defined there was no parent to climb to and no variable table to ask, and
     * every Get and Set in a function typed itself Float. Redefining after the tree is assembled gives them their real
     * types.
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
     * <p>Evaluation is pull-based, so a node hanging off a branch not taken never runs and its memory does not
     * advance: land after two seconds airborne and {@code Previous Value} hands back the value from two seconds ago,
     * and every "did it just change" test downstream misfires. Pulling them once at the end of each run makes the
     * memory track time, which is what they promise; one a statement already read this run answers from its memory
     * without stepping again ({@code EsEventNodes.Memory}).
     */
    List<PortModel> statefulOutputs() {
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
    private volatile List<PortModel> statefulOutputs;

    /** "Where does this start" is not something an author should be able to delete. */
    public void restoreFixedNodesAfterDeserialize() {
        ensureFixedEntry();
    }

    private void ensureFixedEntry() {
        boolean present = graphModel.getNodeModels().stream()
                .anyMatch(model ->
                        model instanceof ICustomNodeModel custom && custom.getNode() instanceof EsEventNodes.Entry);
        if (!present) {
            var data = new GraphNodeCreationData(graphModel, new Vector2f(-260, 0), SpawnFlags.DEFAULT, null);
            CustomGraphModelImpl.createNodeFromData(data, EsEventNodes.Entry.class);
        }
    }

    public static boolean isFixedNode(GraphElementModel model) {
        return model instanceof ICustomNodeModel custom && custom.getNode() instanceof EsEventNodes.Entry;
    }

    /** The entry node to hand {@code GraphExecutor.executeFrom}, or null in a graph without one. */
    @Nullable
    public NodeModel entryNode() {
        for (var model : graphModel.getNodeModels()) {
            if (model instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsEventNodes.Entry
                    && model instanceof NodeModel nodeModel) {
                return nodeModel;
            }
        }
        return null;
    }

    /**
     * ES's Event Graph nodes plus a script's — ES's script nodes and KilaGraph's blueprint library — but KilaGraph's
     * {@code Set Variable}: a blueprint variable lives in the instance's parameter block, which {@code Set Variable}
     * does not write (ES's does, {@link EsEventNodes.SetVariable}).
     *
     * <p>Nothing else is left out: Unreal's Animation Blueprint event graph is an ordinary Blueprint ubergraph — waits,
     * printing, writing the world are all offered — and what may not leave the game thread keeps the graph on it
     * ({@link #unsafeNodeName}), as Unreal's keeps an update with such a node off its worker.
     *
     * <p>Also the deserialisation whitelist: LDLib2 resolves a saved node by fully-qualified class name against this
     * list and silently drops anything missing, so a class that can appear in a saved graph has to be here even if it
     * is hidden from the library panel.
     */
    @Override
    public List<Class<? extends Node>> getSupportNodes() {
        List<Class<? extends Node>> cached = supportNodes;
        if (cached == null) {
            Set<Class<? extends Node>> nodes = new LinkedHashSet<>(NODE_REGISTRY.getNodeClasses());
            nodes.addAll(super.getSupportNodes());
            nodes.remove(SetVarNode.class);
            cached = List.copyOf(nodes);
            supportNodes = cached;
        }
        return cached;
    }

    /**
     * Whether the blueprint runs this entry or caller of a script's — a component's own beginning, an event it is
     * bound to; not a component's end or tick (the blueprint's update is its tick, and Unreal's has neither), input,
     * an rpc, or a notify script's entries (the blueprint's own notify entries are {@link EsEventNodes}'s).
     */
    static boolean runsHere(Class<? extends Node> node) {
        if (node == EsScriptNodes.BeginPlay.class || node == EsDelegateNodes.OnEvent.class) {
            return true;
        }
        if (ScriptHostedEntry.class.isAssignableFrom(node) || EsScriptNodes.RpcCaller.class.isAssignableFrom(node)) {
            return false;
        }
        return !EsEventNodes.NotifyEntry.class.isAssignableFrom(node)
                || NODE_REGISTRY.getNodeClasses().contains(node);
    }

    /**
     * Memoised because deserialisation asks for it once per saved node and scans it linearly, so rebuilding the list
     * each time makes loading a graph quadratic, plus a list per node. Both registries are filled by the annotation
     * scan at mod init and never change afterwards.
     */
    @Nullable
    private volatile List<Class<? extends Node>> supportNodes;

    /**
     * The first node in this graph that says it may not leave the game thread, or {@code null}.
     *
     * <p>The graph answers, not the runner: it is a property of the blueprint, and a crowd shares one graph, so asking
     * per entity would be a thousand identical scans and a thousand identical warnings. Computed once and remembered.
     * The memo is safe because a live document does not mutate the graph object it hands out:
     * {@code AnimationBlueprintComponent.installEventGraph} deserialises a fresh one on every rebuild, and it rebuilds
     * whenever the editor's event tag moves. A saved asset never changes.
     *
     * <p>Subgraphs are walked too: a node dropped into a function would otherwise be missed silently, and the graph
     * would go to a worker and write the world from there.
     */
    @Nullable
    public String unsafeNodeName() {
        if (!unsafeScanned) {
            String found = scanForUnsafeNode(graphModel);
            if (found != null) {
                // logged here, not where the runner refuses: a crowd shares one graph but has a runner each, so warning
                // at the refusal would be a thousand identical lines for one fact about one blueprint
                EntityStudio.LOGGER.warn(
                        "Event Graph stays on the render thread: it contains '{}',"
                                + " which declares that it may not leave the game thread",
                        found);
            }
            unsafeNode = found;
            unsafeScanned = true;
        }
        return unsafeNode;
    }

    private volatile boolean unsafeScanned;

    @Nullable
    private volatile String unsafeNode;

    /**
     * A node of a script's own families — a wait, an event bound, a timer, a custom event called — keeps the graph on
     * the game thread whatever it says: it was written for scripts, which never leave it, so the default "thread safe"
     * it answers was never a statement. Its entries are no part of the update and are not counted; nor are the member
     * nodes, which answer for their member.
     */
    private static boolean scriptOnly(Class<?> node) {
        return EsScriptGraph.NODE_REGISTRY.getNodeClasses().contains(node)
                && !NODE_REGISTRY.getNodeClasses().contains(node)
                && !MemberNodes.CLASSES.contains(node)
                && !ScriptHostedEntry.class.isAssignableFrom(node)
                && node != EsLatentNodes.CustomScriptEvent.class;
    }

    @Nullable
    private static String scanForUnsafeNode(GraphModel model) {
        for (var nodeModel : model.getNodeModels()) {
            // IThreadSafeNode, not AnnotatedNode: KilaGraph's nodes come in three families that meet only at LDLib2's
            // Node — the annotated ones, the info blocks and the contexts they hang off — so asking
            // `instanceof AnnotatedNode` would read two whole families' silence as a yes
            if (nodeModel instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof IThreadSafeNode node
                    && (!node.isThreadSafe() || scriptOnly(node.getClass()))) {
                // a member node is its member — "es_call_function" would not say which one
                if (node instanceof MemberNodes.MemberNode<?> member) {
                    return member.memberRef();
                }
                NodeAttribute attribute = node.getClass().getAnnotation(NodeAttribute.class);
                return attribute == null ? node.getClass().getSimpleName() : attribute.name();
            }
        }
        // null, not empty, for a graph that has never had a subgraph: LDLib2 allocates the list lazily
        var subGraphs = model.getLocalSubGraphs();
        if (subGraphs == null) {
            return null;
        }
        for (var sub : subGraphs) {
            String found = scanForUnsafeNode(sub);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * A script's library — KilaGraph's own entry and the member nodes hidden — without the fixed entry and the script
     * entries the blueprint does not run ({@link #runsHere}).
     */
    @Override
    public List<Class<? extends Node>> getLibrarySupportNodes() {
        return super.getLibrarySupportNodes().stream()
                .filter(node -> node != EsEventNodes.Entry.class && runsHere(node))
                .toList();
    }

    /** Its variables carry the replicate tick (doc 39 §7). */
    @Override
    protected Class<? extends VariableDeclarationModel> variableDeclarationType() {
        return EsVariableDeclarationModel.class;
    }

    @Override
    public boolean canExecuteCommand(IGraphCommand command) {
        if (command instanceof GraphCommands.DeleteElementsCommand delete) {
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
        return pinTypes();
    }

    /**
     * {@link #getSupportTypes} without an Event Graph to ask: what else is typed the way a graph's values are (a State
     * Tree's parameters) offers the same types.
     */
    public static List<TypeHandle> pinTypes() {
        EsTypeHandles.init();
        // before any document is read, as in the constructor
        EsVarTypes.init();
        List<TypeHandle> types = new ArrayList<>(BLUEPRINT_TYPES.getSupportTypes());
        types.add(EsTypeHandles.VECTOR);
        // whatever EntityStudio and its add-ons put in the palette — a mover, and whatever a mod offers. Listed, not
        // hard-coded: a mod's own type has to appear here for its own nodes to be wirable, and it cannot edit this
        // method
        for (TypeHandle handle : EsVarTypes.offered()) {
            if (!types.contains(handle)) {
                types.add(handle);
            }
        }
        return types;
    }

    /**
     * Null, meaning "the same types a pin may carry", which turns the blackboard on (doc 39 §6).
     *
     * <p>Not {@code List.of()}, which it once was so the ABP's own variable table would be the single declaration
     * site: that table was a closed registry of four numeric types with no scope, no default-value editor and no
     * codec, so an ABP could not declare a variable of a type its Event Graph carried happily. There is still exactly
     * one table — this one, which knows how to do all of that.
     */
    @Override
    @Nullable
    public List<TypeHandle> getVariableSupportTypes() {
        return null;
    }

    /**
     * Subgraphs are functions: a named piece of derivation an author can reuse. They work because
     * {@link EsEvalEnvironment#createChild} carries the host down; without it every ES node inside one would read zero
     * with nothing to say so.
     */
    @Override
    public boolean acceptsSubgraphGraph(Graph other) {
        return other instanceof EsEventGraph;
    }
}

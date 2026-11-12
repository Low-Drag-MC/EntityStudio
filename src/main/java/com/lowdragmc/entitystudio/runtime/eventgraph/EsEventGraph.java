package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsDelegateNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.ScriptHostedEntry;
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
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.GraphNodeCreationData;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.GraphElementModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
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
 * The blueprint's <b>Event Graph</b> — Unreal's Animation Blueprint event graph: {@code Blueprint Update
 * Animation} runs once per update, before the pose graph, and works out the variables that graph reads; its other
 * entries run when the blueprint starts, after the pose is evaluated, on a notify, on an event it is bound to.
 *
 * <p><b>It is a script graph</b> (doc 14 §8), as an ability's graph is: one library, one runner, every script's
 * nodes — waits, custom events, events bound, timers, every member — with the blueprint as the run's host (Unreal's
 * AnimInstance, whose latent actions and bound events are its own). What it adds is everything animation-shaped
 * ({@link EsEventNodes}); what it leaves out is a script's entries its host does not run ({@link #runsHere}) and
 * KilaGraph's {@code Set Variable}.
 *
 * <p><b>Variables ARE declared here</b> — this graph's blackboard is the blueprint's variable
 * table (design doc 39 §6). It used to be the other way round: the ABP kept a table of its own and
 * {@link #getVariableSupportTypes} answered empty to stop a second one appearing. What that bought
 * was a table with four types, no scope and no codec, so an ABP could not declare a variable of a
 * type its own graph carried happily. There is still exactly one table; it is the one that already
 * knows how to do all of that.
 *
 * <p>KilaGraph's {@code SetVarNode} is still filtered out of the library, and now for a sharper
 * reason than "nothing reads it": an ABP variable's value lives in the {@code AnimGraphInstance}'s
 * float block, and {@code SetVarNode} writes the store. Reading is bridged
 * ({@code EventGraphVariables}); writing is {@code EsEventNodes.SetVariable}.
 */
public class EsEventGraph extends EsScriptGraph {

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
        com.lowdragmc.entitystudio.runtime.script.EsMovementTypeHandles.init();
        EsEventNodes.init();
        // the script members a blueprint reads — a mover's numbers, the maths — are the same nodes a script places
        MemberNodes.init();
        com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles.init();
        com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles.init();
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
     * A statement wrote {@code varName}. What reads it through ES's {@code Get} needs nothing: a pure
     * node is worked out again for each exec node that reads it (KilaGraph, as Unreal), so the statement
     * after this one reads the write — this used to drop every {@code Get} and everything downstream of
     * it by hand, when a pull was kept for the whole run.
     *
     * <p>⚠️ The other family of readers does need telling. A blackboard node reads KilaGraph's
     * VariableStore rather than the parameter block, so "this variable just changed" has to reach it as
     * a republished value. It is also what lets the harvest tell a write that came from here from one
     * that came from there (EventGraphVariables#harvest).
     */
    static void variableWritten(GraphExecutor executor, String varName) {
        EsEvalEnvironment environment = EsEvalEnvironment.of(executor);
        var instance = environment == null ? null : environment.instance();
        if (instance != null) {
            EventGraphVariables.refresh(instance, environment.variables(), varName);
        }
    }

    /**
     * One notify entry — {@code On Anim Notify}, or a state's begin / tick / end: where to start, and
     * which phase and which name it listens for.
     */
    record NotifyHandler(NodeModel node, String filter, com.lowdragmc.entitystudio.core.notify.NotifyPhase phase) {}

    /**
     * The graph's notify handlers, indexed once: this is a property of the graph, the graph is shared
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
     * <p><b>Twice.</b> A wire is reconciled as each end is redefined, so when both ends retype the
     * first pass sees one new type against one old one, parks the wire on a conflict marker, and
     * nothing looks again. The second pass runs with both ends already correct and revives it.
     * Redefining is idempotent, so the extra pass costs only time. (The same dance
     * {@code AnimationBlueprint.refreshVariableTypedNodes} does for the pose graph — and for the
     * same reason: without it a Get→Set pair on one variable is exactly the shape that strands.)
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
     * them once at the end of each run makes the memory track time, which is what they promise; one a
     * statement already read this run answers from its memory without stepping again
     * ({@code EsEventNodes.Memory}).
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
     * <p>Also the deserialisation whitelist: LDLib2 resolves a saved node by fully-qualified class
     * name against this list and <b>silently drops</b> anything missing, so a class that can appear
     * in a saved graph has to appear here even if it is hidden from the library panel.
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
     * Memoised because deserialisation asks for it <b>once per saved node</b> and then scans it
     * linearly, so rebuilding a ~160-entry list each time turns loading a graph into quadratic work
     * plus a list per node. Both registries are populated by the annotation scan at mod init and
     * never change afterwards.
     */
    @Nullable
    private volatile List<Class<? extends Node>> supportNodes;

    /**
     * The first node in this graph that says it may not leave the game thread, or {@code null}.
     *
     * <p><b>Why the graph answers and not the runner.</b> This is a property of the blueprint, and a
     * crowd shares one graph — asking per entity would be a thousand identical scans and, worse, a
     * thousand identical warnings in the log. Computed once here and remembered.
     *
     * <p>⚠️ The memo is safe because a live document does not mutate the graph object it hands out:
     * {@code AnimationBlueprintComponent.installEventGraph} deserialises a fresh one on every
     * rebuild, and it rebuilds whenever the editor's event tag moves. A saved asset never changes at
     * all.
     *
     * <p><b>Subgraphs are walked too.</b> A node an author dropped into a function is the case that
     * would otherwise be missed, and missing it is silent: the graph goes to a worker and writes the
     * world from there on some frame, in some world, for some player.
     */
    @Nullable
    public String unsafeNodeName() {
        if (!unsafeScanned) {
            String found = scanForUnsafeNode(graphModel);
            if (found != null) {
                // ⚠️ Logged HERE, not where the runner refuses. A crowd shares one graph but has a
                // runner each, so warning at the refusal would be a thousand identical lines for
                // one fact about one blueprint.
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
     * ⚠️ A node of a script's own families — a wait, an event bound, a timer, a custom event called — keeps the graph
     * on the game thread whatever it says: it was written for scripts, which never leave it, so the default "thread
     * safe" it answers was never a statement. Its entries are no part of the update, and are not counted; nor are the
     * member nodes, which answer for their member.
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
            // ⚠️ IThreadSafeNode, not AnnotatedNode. KilaGraph's nodes come in three families that
            // meet only at LDLib2's Node — the annotated ones, the info blocks and the contexts
            // they hang off — so asking `instanceof AnnotatedNode` would read two whole families'
            // silence as a yes, which is the shape of a guard that is green because it never looked.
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
        // ⚠️ null, not empty, for a graph that has never had a subgraph — LDLib2 allocates the list
        // lazily. Assuming a list here took 37 GameTests down with it.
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
    public boolean canExecuteCommand(com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.IGraphCommand command) {
        if (command
                instanceof
                com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.GraphCommands.DeleteElementsCommand delete) {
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
     * {@link #getSupportTypes} without an Event Graph to ask — what else is typed the way a graph's values are (a State Tree's
     * parameters) offers the same types.
     */
    public static List<TypeHandle> pinTypes() {
        EsTypeHandles.init();
        // Before any document is read: a blueprint naming a type nothing registered gets a numeric
        // placeholder of the recorded width, and for a reference that width is zero — so the
        // variable would come back as a nameless zero-wide number instead of a mover.
        com.lowdragmc.entitystudio.runtime.animation.EsVarTypes.init();
        List<TypeHandle> types = new ArrayList<>(BLUEPRINT_TYPES.getSupportTypes());
        types.add(EsTypeHandles.VECTOR);
        // Whatever EntityStudio and its add-ons put in the palette — a mover, and whatever a mod
        // offers. Listed rather than hard-coded because a mod's own type has to appear here for its
        // own nodes to be wirable, and it cannot edit this method.
        for (TypeHandle handle : com.lowdragmc.entitystudio.runtime.animation.EsVarTypes.offered()) {
            if (!types.contains(handle)) {
                types.add(handle);
            }
        }
        return types;
    }

    /**
     * <b>Null, meaning "the same types a pin may carry"</b> — which is what turns the blackboard on
     * (design doc 39 §6).
     *
     * <p>⚠️ This used to be {@code List.of()}, on the reasoning that the ABP's own variable table
     * was the single declaration site and a second one could drift. The reasoning was right; the
     * conclusion had it backwards. Suppressing the blackboard did not remove the second table, it
     * just made <i>ours</i> the one that existed — a closed registry of four numeric types, with no
     * scope, no default-value editor and no codec, so an ABP could not declare a variable of a type
     * the Event Graph was perfectly happy to carry. There is still exactly one table. It is this
     * one, and it is the one that already knows how to do all of that.
     */
    @Override
    @Nullable
    public List<TypeHandle> getVariableSupportTypes() {
        return null;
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

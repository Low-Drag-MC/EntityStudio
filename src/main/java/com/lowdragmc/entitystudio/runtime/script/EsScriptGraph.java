package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.kilagraph.blueprint.BlueprintGraph;
import com.lowdragmc.kilagraph.graph.type.KGGraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A script attached to a prefab component.</b> One graph type, whose entry points are contributed
 * by whatever hosts it.
 *
 * <p>The first host is {@code PlayerInputComponent}, which contributes one entry per input action
 * ({@code InputActionEvent}) and runs the ones that fired. Nothing about this class knows that: it
 * offers {@link #entriesOf} and the host decides what an entry is. A component that later wants
 * {@code On Begin Play} or {@code On Tick} adds an entry node and a host, not a second graph type
 * with a second overlapping node library.
 *
 * <h2>⚠️ Not a subclass of {@link BlueprintGraph}, and the reason first given for that was wrong</h2>
 *
 * <p>What is true: LDLib2 matches {@code graphTypes} by <b>exact class identity</b>
 * ({@code GraphNodeRegistry.create}: {@code if (gt == graphClass)}). So a node declared against
 * {@code BlueprintGraph} lands in KilaGraph's registry and one declared against this class lands in
 * ours, and <b>either way this class has to merge the two lists</b> — declaring ES's own nodes
 * against {@code BlueprintGraph} instead would push them into every other blueprint editor in the
 * game, which is not ours to do.
 *
 * <p>What was <i>claimed</i>, and is false: that subclassing "inherits none of KilaGraph's nodes".
 * It inherits them fine — {@code getSupportNodes()} returns a static registry. Subclassing does not
 * save the merge; it saves everything <i>else</i> {@code BlueprintGraph} declares, and the cost of
 * not having it is on this class in plain sight: {@link #getSupportTypes()} delegates to a throwaway
 * instance built for no other purpose, and {@link #createGraphModel()} was simply forgotten — which
 * is the bug that method now documents.
 *
 * <p>So this is composition <b>by inertia</b>, not by design. Nothing in LDLib2, KilaGraph or this
 * project branches on {@code instanceof BlueprintGraph}, so extending it is available and would make
 * the two omissions above impossible.
 *
 * <h2>Variables are KilaGraph's here, unlike the Event Graph</h2>
 *
 * <p>{@code EsEventGraph} suppresses the blackboard because the ABP variable table is the single
 * source and two tables that can drift is a bug shape. A script has no such table — it derives a
 * request from input and forgets — so KilaGraph's own variables are simply the variables, and
 * {@code SetVarNode} stays in the library.
 */
public class EsScriptGraph extends Graph {

    public static final GraphNodeRegistry NODE_REGISTRY = GraphNodeRegistry.create(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "script_graph"),
            EsScriptGraph.class);

    /** Only ever asked for its type list; building one costs a bare graph model and nothing else. */
    private static final BlueprintGraph BLUEPRINT_TYPES = new BlueprintGraph();

    /**
     * <b>No fixed entry, and that is the design rather than an omission.</b>
     *
     * <p>A script is entered from wherever its host says — for input that is an
     * {@code InputActionEvent} per action, and a graph may hold several or none. There was a fixed,
     * undeletable {@code On Produce Input} node here that ran the whole graph every simulation tick;
     * it is gone because "respond to input" is not a thing that happens every tick, and making it
     * one meant the graph ran twenty times a second to discover that nothing had been pressed.
     *
     * <p>The zero-argument constructor is the one LDLib2 reaches for reflectively, including for
     * <b>local subgraphs</b> — which are entered from their parent and have no start of their own.
     * {@code EsEventGraph} records what injecting one there cost: a stray, undeletable Entry node
     * inside every function an author wrote.
     */
    public EsScriptGraph() {
        EsInputNodes.init();
    }

    /**
     * Every entry node of a given kind, in graph order — what a host runs from.
     *
     * <p>The host decides what an entry <i>is</i>: {@code PlayerInputComponent} asks for
     * {@code InputActionEvent} and runs the ones whose action fired. A graph with none is a graph
     * that does nothing, which is what a freshly created one is.
     */
    public List<NodeModel> entriesOf(Class<?> nodeType) {
        List<NodeModel> found = new ArrayList<>(2);
        for (var model : graphModel.getNodeModels()) {
            if (model instanceof ICustomNodeModel custom
                    && nodeType.isInstance(custom.getNode())
                    && model instanceof NodeModel nodeModel) {
                found.add(nodeModel);
            }
        }
        return found;
    }

    /**
     * ES's script nodes plus KilaGraph's blueprint library.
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
            nodes.addAll(BlueprintGraph.NODE_REGISTRY.getNodeClasses());
            cached = List.copyOf(nodes);
            supportNodes = cached;
        }
        return cached;
    }

    /** Memoised: deserialisation asks once per saved node and scans it linearly. */
    @Nullable
    private volatile List<Class<? extends Node>> supportNodes;

    /**
     * Hides KilaGraph's own {@code EntryNode}, which would be a second start with no host behind it
     * — nothing would ever run it, and an author would reasonably expect otherwise.
     */
    @Override
    public List<Class<? extends Node>> getLibrarySupportNodes() {
        return getSupportNodes().stream()
                .filter(node -> node != com.lowdragmc.kilagraph.blueprint.nodes.exec.EntryNode.class)
                .toList();
    }

    /**
     * <b>KilaGraph's model, which is where its wire rules are.</b>
     *
     * <p>⚠️ <b>This was missing, and the graph silently had LDLib2's strict typing instead.</b>
     * {@code BlueprintGraph} returns a {@link KGGraphModel}, and everything a KilaGraph node assumes
     * about what may be wired to what lives in that class's {@code canAssignTo} — not in the nodes.
     * A graph that composes KilaGraph's node library, as this one does, and then leaves the model at
     * the default gets the nodes without the rules that make them connectable:
     *
     * <ul>
     *   <li><b>vector of any width into any vector pin</b> — so Break Vector, whose {@code in} is the
     *       any-width {@code VECTOR}, refused a {@code Vector2f}. That is what was reported.</li>
     *   <li><b>{@code UNKNOWN} to anything</b> — so Cast, Select, and every list and map node, whose
     *       pins are typed from an option, could not be wired at all.</li>
     *   <li><b>any Number to any Number</b> — an int output would not go into a float input.</li>
     *   <li><b>anything to String</b>.</li>
     * </ul>
     *
     * <p>It reads as "KilaGraph is broken in this editor" and it is one absent override. Every other
     * graph type in this project has it; this was the only one that did not.
     */
    @Override
    protected CustomGraphModelImpl createGraphModel() {
        return new KGGraphModel(this);
    }

    @Override
    public List<TypeHandle> getSupportTypes() {
        return BLUEPRINT_TYPES.getSupportTypes();
    }

    /** Subgraphs are functions — see {@link EsScriptEnv}, which is what carries the host into one. */
    @Override
    public boolean acceptsSubgraphGraph(Graph other) {
        return other instanceof EsScriptGraph;
    }
}

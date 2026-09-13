package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes.NotifyEntry;
import com.lowdragmc.kilagraph.blueprint.BlueprintGraph;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.EntryNode;
import com.lowdragmc.kilagraph.graph.type.KGGraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A script attached to a prefab component.</b> One graph type, whose entry points are contributed
 * by whatever hosts it.
 *
 * <p>There are two hosts. {@code PlayerInputComponent} contributes one entry per input action
 * ({@code InputActionEvent}) and runs the ones that fired; {@code ScriptComponent} contributes
 * {@code On Begin Play}, {@code On End Play}, {@code On Tick} and the notify and rpc entries.
 * Nothing about this class knows either: it offers {@link #entriesOf} and the host decides what an
 * entry is, so a third kind of run is an entry node and a host rather than a second graph type
 * with a second overlapping node library.
 *
 * <h2>It extends {@link BlueprintGraph}, and the merge below is the only thing that costs</h2>
 *
 * <p>LDLib2 matches {@code graphTypes} by <b>exact class identity</b>
 * ({@code GraphNodeRegistry.create}: {@code if (gt == graphClass)}). So ES's own nodes, declared
 * against this class, land in our registry and KilaGraph's land in its own — and
 * {@link #getSupportNodes()} has to put the two together <b>whether or not this class extends
 * anything</b>. Declaring ES's nodes against {@code BlueprintGraph} instead would push them into
 * every other blueprint editor in the game, which is not ours to do.
 *
 * <p>⚠️ <b>It did not extend it, on a stated reason that was false</b> — that subclassing "inherits
 * none of KilaGraph's nodes". It inherits them fine; {@code getSupportNodes()} returns a static
 * registry. What composition actually cost was everything {@code BlueprintGraph} declares
 * <i>besides</i> its nodes, and both of those went wrong in the obvious way: the type list was a
 * throwaway {@code BlueprintGraph} instance built for no other purpose, and the graph model — where
 * <b>every one of KilaGraph's wire rules lives</b> — was simply forgotten, so this editor offered
 * KilaGraph's whole library and then refused to connect it. See {@code ScriptGraphWiringGameTest}.
 *
 * <p>Inheriting makes both of those impossible rather than merely fixed. Nothing in LDLib2,
 * KilaGraph or this project branches on {@code instanceof BlueprintGraph}, so the change costs
 * nothing elsewhere.
 *
 * <h2>Variables are KilaGraph's here, unlike the Event Graph</h2>
 *
 * <p>{@code EsEventGraph} suppresses the blackboard because the ABP variable table is the single
 * source and two tables that can drift is a bug shape. A script has no second table: KilaGraph's
 * own variables <b>are</b> the script's variables, and the ones declared exposed are the rows the
 * script component shows in the Inspector — one table, read from both ends. So the blackboard
 * stays, and {@code SetVarNode} stays in the library.
 */
public class EsScriptGraph extends BlueprintGraph {

    public static final GraphNodeRegistry NODE_REGISTRY = GraphNodeRegistry.create(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "script_graph"),
            EsScriptGraph.class);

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
        EsScriptNodes.init();
        EsPrefabNodes.init();
        EsMontageNodes.init();
        EsAnimVariableNodes.init();
        EsLatentNodes.init();
        EsFxNodes.init();
        EsCollisionNodes.init();
        EsCombatNodes.init();
        EsScriptTypeHandles.init();
    }

    /**
     * KilaGraph's model — every one of its wire rules — with the extra types a blackboard variable
     * can be: an {@code ESObject} of the tree, an {@code ESComponent} of one, and a handle to every
     * registered asset kind (design doc 24 §12.3 item 6). Declared exposed, such a variable is a
     * reference row on the script component, dragged from the Hierarchy or picked from the asset
     * library; read in the graph, an {@code ESObject} is what a {@code target} pin takes.
     */
    @Override
    protected CustomGraphModelImpl createGraphModel() {
        return new KGGraphModel(this) {
            @Override
            public List<TypeHandle> getVariableSupportTypes() {
                List<TypeHandle> types = new ArrayList<>(super.getVariableSupportTypes());
                // an object of the tree, a component of one, and a reference into each asset
                // library — all of them exposable, each with its own Inspector row (ScriptVariableKinds)
                addOnce(types, EsScriptTypeHandles.OBJECT);
                addOnce(types, EsScriptTypeHandles.COMPONENT);
                for (TypeHandle asset : EsAssetTypeHandles.all()) {
                    addOnce(types, asset);
                }
                return types;
            }

            private void addOnce(List<TypeHandle> types, TypeHandle handle) {
                if (!types.contains(handle)) {
                    types.add(handle);
                }
            }

            /**
             * Before the graph is written out, every node whose pins mirror a declaration on
             * <b>another</b> node writes that declaration down — a caller of a {@code Custom Event}
             * and a caller of an rpc entry alike. A load builds one node at a time and each defines
             * itself as it arrives, so without this a caller saved before what it names comes back
             * with no parameter pins and drops every wire and constant on them. See
             * {@link EventParams#mirrorCallers} and {@link EsScriptNodes#mirrorRpcCallers}.
             */
            @Override
            public CompoundTag serializeNBT(HolderLookup.Provider provider) {
                EventParams.mirrorCallers(this);
                EsScriptNodes.mirrorRpcCallers(this);
                return super.serializeNBT(provider);
            }
        };
    }

    /**
     * Every notify entry of one phase, in graph order — what an {@code es:script} handler runs
     * from. The filter each carries is read with {@link #notifyFilterOf} at delivery, so an
     * author changing it in an open editor is seen on the next fire.
     */
    public List<NodeModel> notifyEntries(NotifyPhase phase) {
        List<NodeModel> found = new ArrayList<>(2);
        for (var model : graphModel.getNodeModels()) {
            if (model instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof NotifyEntry entry
                    && entry.phase() == phase
                    && model instanceof NodeModel nodeModel) {
                found.add(nodeModel);
            }
        }
        return found;
    }

    /** The name filter a notify entry node carries; empty for a node that is not one. */
    public static String notifyFilterOf(NodeModel node) {
        return node instanceof ICustomNodeModel custom
                && custom.getNode() instanceof NotifyEntry entry
                ? entry.notifyFilter() : "";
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
            // super's, not BlueprintGraph.NODE_REGISTRY directly: the registry is what the
            // superclass answers with, and going around it would silently stop tracking anything
            // it decides to add
            nodes.addAll(super.getSupportNodes());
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
                .filter(node -> node != EntryNode.class)
                .toList();
    }

    /** Subgraphs are functions — see {@link EsScriptEnv}, which is what carries the host into one. */
    @Override
    public boolean acceptsSubgraphGraph(Graph other) {
        return other instanceof EsScriptGraph;
    }
}

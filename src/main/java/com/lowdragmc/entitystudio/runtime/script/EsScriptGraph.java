package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes.NotifyEntry;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.script.member.MemberGraphModel;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.MemberTargets;
import com.lowdragmc.entitystudio.runtime.script.member.PinTypes;
import com.lowdragmc.kilagraph.blueprint.BlueprintGraph;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.EntryNode;
import com.lowdragmc.kilagraph.graph.type.KGGraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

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
 * <h2>Variables are KilaGraph's here</h2>
 *
 * <p>KilaGraph's own variables <b>are</b> the script's variables, and the ones declared exposed are the rows the
 * script component shows in the Inspector — one table, read from both ends. So the blackboard stays, and
 * {@code SetVarNode} stays in the library. An Animation Blueprint's Event Graph is a script graph too
 * ({@code EsEventGraph}, doc 14 §8) whose variables are the blueprint's parameter block, which KilaGraph's
 * {@code SetVarNode} does not write — so there it is ES's {@code Set Variable} instead.
 */
public class EsScriptGraph extends BlueprintGraph {

    public static final GraphNodeRegistry NODE_REGISTRY = GraphNodeRegistry.create(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "script_graph"), EsScriptGraph.class);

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
        EsAnimVariableNodes.init();
        EsLatentNodes.init();
        EsDelegateNodes.init();
        MemberNodes.init();
        EsScriptTypeHandles.init();
        EsTagTypeHandles.init();
        EsMovementTypeHandles.init();
        MontageFilterPin.init();
        CollisionFilterPins.init();
        NavigationPins.init();
        PerceptionPins.init();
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
        return new ScriptGraphModel(this);
    }

    /**
     * A script graph's model — KilaGraph's, with what every graph of a script's kind adds: its members aimed by its
     * kind, the variable types it may declare, callers that write down what they mirror, and member pins that take a
     * tree reference. An Animation Blueprint's Event Graph has one too, with its own variable table
     * ({@code EsEventGraphModel}).
     */
    public static class ScriptGraphModel extends KGGraphModel implements MemberGraphModel {

        private final EsScriptGraph graph;

        public ScriptGraphModel(EsScriptGraph graph) {
            super(graph);
            this.graph = graph;
        }

        @Override
        public Class<?> memberGraphType() {
            return graph.getClass();
        }

        @Override
        public List<TypeHandle> getVariableSupportTypes() {
            List<TypeHandle> types = new ArrayList<>(super.getVariableSupportTypes());
            for (TypeHandle handle : variableTypes()) {
                addOnce(types, handle);
            }
            for (TypeHandle extra : graph.extraVariableTypes()) {
                addOnce(types, extra);
            }
            return types;
        }

        /** The types a variable may be beyond KilaGraph's own. */
        protected List<TypeHandle> variableTypes() {
            List<TypeHandle> types = new ArrayList<>();
            // an object of the tree, a component of one, and a reference into each asset
            // library — all of them exposable, each with its own Inspector row (ScriptVariableKinds)
            types.add(EsScriptTypeHandles.OBJECT);
            types.add(EsScriptTypeHandles.COMPONENT);
            types.addAll(EsAssetTypeHandles.all());
            // a tag, a set of tags, a query — each editable on the variable and exposable
            types.addAll(EsTagTypeHandles.all());
            // a colour, Unreal's LinearColor variable (doc 49)
            types.add(TypeHandles.HDR_COLOR);
            return types;
        }

        @Override
        public Class<? extends VariableDeclarationModel> getVariableDeclarationModelType() {
            return graph.variableDeclarationType();
        }

        private static void addOnce(List<TypeHandle> types, TypeHandle handle) {
            if (!types.contains(handle)) {
                types.add(handle);
            }
        }

        /**
         * Before the graph is written out, every node whose pins mirror a declaration on
         * <b>another</b> node writes that declaration down — a caller of a {@code Custom Script Event}
         * and a caller of an rpc entry alike. A load builds one node at a time and each defines
         * itself as it arrives, so without this a caller saved before what it names comes back
         * with no parameter pins and drops every wire and constant on them. See
         * {@link EventParams#mirrorCallers} and {@link EsScriptNodes#mirrorRpcCallers}.
         */
        @Override
        public CompoundTag serializeNBT(HolderLookup.Provider provider) {
            EventParams.mirrorCallers(this);
            EsScriptNodes.mirrorRpcCallers(this);
            MemberNodes.mirror(this);
            return super.serializeNBT(provider);
        }

        /**
         * KilaGraph's rules, and one of ours: on a member's node, a pin typed as a component class — its
         * target, or a parameter — also takes an object, or a component of any kind, of the tree, which is
         * resolved when the node runs ({@link MemberTargets#acceptsTreeReference}). What every
         * {@code target} pin here always took, now that a target pin says which kind it wants.
         *
         * <p>⚠️ Only there: a hand-written node's component pin — Is Component Enabled's — wants the
         * component itself and resolves nothing, so an object wired into it would arrive as the wrong type.
         */
        @Override
        public boolean canAssignTo(PortModel destination, PortModel source) {
            // a colour wired with a vector or a number, read on arrival (doc 49)
            if (PinTypes.colorWire(destination.getDataTypeHandle(), source.getDataTypeHandle())) {
                return true;
            }
            if (destination.getNodeModel() instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof MemberNodes.MemberNode<?>
                    && destination.getPortDataType() instanceof Class<?> to
                    && source.getPortDataType() instanceof Class<?> from
                    && MemberTargets.acceptsTreeReference(to, from)) {
                return true;
            }
            return super.canAssignTo(destination, source);
        }

        @Override
        public void deserializeNBT(HolderLookup.Provider provider, CompoundTag tag) {
            warnAboutRetiredPins(tag);
            super.deserializeNBT(provider, tag);
        }
    }

    /**
     * What a variable declared in a graph of this kind is — LDLib2's, or a subclass that says more about it (a state tree
     * node graph's says what the variable is to the tree). Read back as the same class ({@code GraphModel}
     * {@code newVariableDeclarationForLoad}).
     */
    protected Class<? extends VariableDeclarationModel> variableDeclarationType() {
        return VariableDeclarationModel.class;
    }

    /** The types a variable of a graph of this kind can be besides every script's. */
    protected List<TypeHandle> extraVariableTypes() {
        return List.of();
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
        return node instanceof ICustomNodeModel custom && custom.getNode() instanceof NotifyEntry entry
                ? entry.notifyFilter()
                : "";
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
     *
     * <p>And the four member nodes, which are nothing until they name a member: the menu offers each
     * member as its own entry instead ({@code ScriptGraphView}), as Unreal's offers every function rather
     * than one {@code Call Function} with a list in it.
     */
    @Override
    public List<Class<? extends Node>> getLibrarySupportNodes() {
        return getSupportNodes().stream()
                .filter(node -> node != EntryNode.class && !MemberNodes.CLASSES.contains(node))
                .toList();
    }

    /** Subgraphs are functions — see {@link EsScriptEnv}, which is what carries the host into one. */
    @Override
    public boolean acceptsSubgraphGraph(Graph other) {
        return other instanceof EsScriptGraph;
    }

    // ---- what a build that deleted a pin owes the author who saved one ----

    /**
     * A pin this build no longer has, on a node that used to carry it.
     *
     * @param nodeClass the saved {@code nodeClass}, which is what a graph stores as a node's identity
     * @param portId    the pin's id in the saved constants
     * @param advice    what to do instead, in the author's terms
     */
    private record RetiredPin(String nodeClass, String portId, String advice) {}

    private static final String NODES = "com.lowdragmc.entitystudio.runtime.script.EsScriptNodes$";
    private static final String RPC_ADVICE =
            "declare the call's parameters on its entry and wire them one per pin — an rpc no longer "
                    + "carries an untyped compound";

    private static final List<RetiredPin> RETIRED = List.of(
            new RetiredPin(NODES + "CallServerRpc", "args", RPC_ADVICE),
            new RetiredPin(NODES + "CallClientRpc", "args", RPC_ADVICE),
            new RetiredPin(NODES + "CallMulticastRpc", "args", RPC_ADVICE));

    /**
     * <b>Says once, per script, that a saved pin is about to be dropped.</b>
     *
     * <p>⚠️ Read off the <b>tag</b>, before the load, because afterwards there is nothing left to
     * read. LDLib2 keeps a vanished port that still has a <i>wire</i> as a visible placeholder, so
     * that half announces itself on the canvas; a pin that only had a <b>constant</b> on it is
     * removed outright and its value goes with it, silently — the author's "attack" string or their
     * built compound simply is not there any more, on a node that otherwise looks fine.
     *
     * <p>Deliberately a small explicit table and not a general "compare the tag to the definition"
     * scan: the general form would fire for every legitimate node change in every build, and a
     * warning that cries wolf is one nobody reads. Each entry is a pin this project actually deleted,
     * and each says what to do instead.
     *
     * <p>⚠️ The serializer writes a graph's lists, and a node's constants, one level down under
     * {@code _additional}. Read at the top, as this was, it found nothing in a real save — its test built
     * the tag by hand in the same wrong shape, and passed.
     */
    private static void warnAboutRetiredPins(CompoundTag tag) {
        CompoundTag body = additional(tag);
        if (!body.contains("nodes")) {
            return;
        }
        var nodes = body.getList("nodes", Tag.TAG_COMPOUND);
        for (int i = 0; i < nodes.size(); i++) {
            CompoundTag node = nodes.getCompound(i);
            String nodeClass = node.getString("nodeClass");
            CompoundTag saved = additional(node);
            if (nodeClass.isEmpty() || !saved.contains("inputConstants")) {
                continue;
            }
            CompoundTag constants = saved.getCompound("inputConstants");
            for (RetiredPin retired : RETIRED) {
                if (retired.nodeClass().equals(nodeClass) && constants.contains(retired.portId())) {
                    ESRpc.warnOnce(
                            "retired-pin:" + nodeClass + ":" + retired.portId(),
                            "a saved script sets '{}' on {}, a pin this build no longer has — the value "
                                    + "is dropped on load; {}",
                            retired.portId(),
                            nodeClass.substring(nodeClass.indexOf('$') + 1),
                            retired.advice());
                }
            }
        }
    }

    private static CompoundTag additional(CompoundTag tag) {
        return tag.contains("_additional", Tag.TAG_COMPOUND) ? tag.getCompound("_additional") : tag;
    }
}

package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * One deserialised Event Graph per blueprint, shared by every entity playing it.
 *
 * <p><b>Sharing the graph is the whole performance story.</b> KilaGraph caches its prepared form —
 * the slot layout, the resolved input sources, the per-node dispatch tag — against the graph model's
 * identity, so a thousand entities pointing at one graph object build that structure once and then
 * only carry their own value slots. A thousand entities each deserialising their own copy would
 * build it a thousand times and share nothing.
 *
 * <p>Keyed by reference and invalidated by tag identity, the same trick {@code SharedBindings} uses:
 * saving an asset produces a different tag instance, so an edit is noticed without diffing anything.
 */
public final class SharedEventGraphs {

    private record Entry(CompoundTag tag, EsEventGraph graph) {}

    private static final Map<String, Entry> CACHE = new HashMap<>();

    private SharedEventGraphs() {}

    /**
     * The graph for a blueprint reference, deserialised once.
     *
     * @param params the blueprint's compiled variable table — what the graph's Get/Set pins type
     *               themselves against
     * @return null when the tag does not describe a usable graph; the blueprint simply has no Event
     * Graph, which is every blueprint that has not asked for one
     */
    @Nullable
    public static synchronized EsEventGraph get(String ref, CompoundTag tag, ParameterTable params) {
        Entry cached = CACHE.get(ref);
        if (cached != null && cached.tag() == tag) {
            return cached.graph();
        }
        EsEventGraph graph = deserialize(tag, params);
        CACHE.put(ref, new Entry(tag, graph));
        return graph;
    }

    /**
     * A private copy, for a caller that must not share one.
     *
     * <p>The editor preview: it runs the document it is editing, so its graph is invalidated and
     * rebuilt constantly. Putting that in the shared cache would hand every world entity playing the
     * same blueprint a graph that keeps changing under a frozen executor — wrong answers, no error.
     */
    @Nullable
    public static EsEventGraph deserializeStandalone(CompoundTag tag, ParameterTable params) {
        return deserialize(tag, params);
    }

    @Nullable
    private static EsEventGraph deserialize(CompoundTag tag, ParameterTable params) {
        try {
            // Straight to the graph model rather than through GraphResource: the resource API's
            // signatures name editor GUI types, and this path runs on a dedicated server too.
            EsEventGraph graph = new EsEventGraph(false);
            // BEFORE deserialising, not after: a Get/Set node types its pin from the variable table
            // while it is being defined, and deserialisation defines every node. Bind the table
            // afterwards and every pin has already settled on Float — a vector arrives as its first
            // component, silently, with a wire that still looks connected.
            graph.setVariableTypes(typesOf(params));
            graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), tag);
            graph.restoreFixedNodesAfterDeserialize();
            graph.refreshVariableTypedNodes();
            // before any executor sees it: each entity keeps its member calls in the slots this numbers
            MemberNodes.numberShared(graph.graphModel);
            warnAboutMissingNodes(graph);
            return graph;
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("Event Graph failed to load; the blueprint will run without one", e);
            return null;
        }
    }

    /**
     * Says so when a saved node's class is not on the graph anymore.
     *
     * <p>LDLib2 keeps such a node with a null implementation, and the executor neither runs it nor
     * flows past it — so every statement after it stops, permanently, with nothing in the log. No
     * fallback is attempted: an author fixes this in the editor, and a graph that quietly rewired
     * itself would be harder to fix than one that stopped. The point is only that it is not silent.
     */
    private static void warnAboutMissingNodes(EsEventGraph graph) {
        int missing = 0;
        for (var model : graph.graphModel.getNodeModels()) {
            if (model instanceof ICustomNodeModel custom && custom.getNode() == null) {
                missing++;
            }
        }
        if (missing > 0) {
            EntityStudio.LOGGER.warn(
                    "Event Graph has {} node(s) whose class is no longer registered; "
                            + "execution stops at the first of them. Open the blueprint and replace them.",
                    missing);
        }
    }

    /** Reads declared types out of the compiled table, so a running graph types pins exactly as the editor did. */
    private static Function<String, VarType> typesOf(ParameterTable params) {
        return name -> {
            int index = params.indexOf(name);
            return index < 0 ? null : params.type(index);
        };
    }

    /**
     * Drops everything.
     *
     * <p>An entry holds the event NBT, the graph, and through the graph's variable-type binding the
     * first {@code ParameterTable} it was built with — and it also pins KilaGraph's prepared-graph
     * cache key. Keyed by blueprint reference, so closing one project and opening another would
     * otherwise keep every graph either of them ever loaded, forever.
     */
    public static synchronized void clear() {
        CACHE.clear();
    }
}

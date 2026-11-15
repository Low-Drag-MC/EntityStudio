package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.util.IdentityWeakCache;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * One deserialised Event Graph per blueprint, shared by every entity playing it.
 *
 * <p>Sharing the graph is the whole performance story: KilaGraph caches its prepared form — the slot layout, the
 * resolved input sources, the per-node dispatch tag — against the graph model's identity, so a thousand entities
 * pointing at one graph object build that structure once and then carry only their own value slots.
 *
 * <p>Keyed by the saved tag's identity, and kept only while something holds that tag — the library, or an entity
 * playing it: saving an asset produces a different tag instance, so an edit is noticed without diffing anything, and an
 * unloaded blueprint's graph goes with it (doc 66 §7.1).
 */
public final class SharedEventGraphs {

    /** Empty for a tag that does not describe a usable graph, so it is not read again. */
    private static final IdentityWeakCache<CompoundTag, Optional<EsEventGraph>> GRAPHS = new IdentityWeakCache<>();

    private SharedEventGraphs() {}

    /**
     * The graph saved in a blueprint's tag, deserialised once. Read holding no lock, so a preload reading one ahead
     * holds up no entity asking for another; two threads reading one at once are both handed the one kept first.
     *
     * @param params the blueprint's compiled variable table, which the graph's Get/Set pins type themselves against
     * @return null when the tag does not describe a usable graph; the blueprint then runs with no Event Graph
     */
    @Nullable
    public static EsEventGraph get(CompoundTag tag, ParameterTable params) {
        return GRAPHS.get(tag, saved -> Optional.ofNullable(deserialize(saved, params)))
                .orElse(null);
    }

    /**
     * A private copy, for a caller that must not share one: the editor preview, which runs the document it is editing,
     * so its graph is rebuilt constantly. In the shared cache it would hand every world entity playing the same
     * blueprint a graph that keeps changing under a frozen executor — wrong answers, no error.
     */
    @Nullable
    public static EsEventGraph deserializeStandalone(CompoundTag tag, ParameterTable params) {
        return deserialize(tag, params);
    }

    @Nullable
    private static EsEventGraph deserialize(CompoundTag tag, ParameterTable params) {
        try {
            // straight to the graph model rather than through GraphResource: the resource API's signatures name editor
            // GUI types, and this path runs on a dedicated server too
            EsEventGraph graph = new EsEventGraph(false);
            // before deserialising, not after: a Get/Set node types its pin from the variable table while it is being
            // defined, and deserialisation defines every node. Bound afterwards, every pin has already settled on Float
            // and a vector arrives as its first component, silently, over a wire that still looks connected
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
     * Says so when a saved node's class is not on the graph anymore. LDLib2 keeps such a node with a null
     * implementation, and the executor neither runs it nor flows past it, so every statement after it stops for good
     * with nothing in the log. No fallback is attempted: an author fixes this in the editor, and a graph that quietly
     * rewired itself would be harder to fix than one that stopped. The point is only that it is not silent.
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

    /** Drops everything: a world left. */
    public static void clear() {
        GRAPHS.clear();
    }
}

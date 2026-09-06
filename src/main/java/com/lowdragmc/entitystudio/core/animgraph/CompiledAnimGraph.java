package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The immutable compiled form of an animation graph: skeleton-agnostic, clips referenced by
 * name. Produced by the compiler back-end from {@code IRGraph}; bound to a concrete skeleton
 * via {@link AnimGraphBinding#bind}.
 *
 * <p>{@code roots} holds {@link #MAIN_ROOT} plus one entry per animation layer this blueprint
 * declares. A layer root is the <b>linkable</b> form of that layer: it is what another
 * blueprint's {@code Linked Anim Layer} node evaluates when it links to this one. The same
 * layer is compiled a second time, inline at each of this blueprint's own call sites, which is
 * what gives a layer called twice two independent playbacks.
 */
public final class CompiledAnimGraph {
    public static final String MAIN_ROOT = "Main";

    private final Map<String, AnimNode> roots;
    /** Layer name → its declared signature; keys match {@link #roots} minus {@link #MAIN_ROOT}. */
    private final Map<String, IRLayer> layers;
    /**
     * Sync group index → its authored name. Kept so a linked layer's groups can be matched onto
     * the host's <b>by name</b> at link time: the indices are per-compile and two blueprints
     * agree on nothing but the names (design doc 06 §7).
     */
    private final String[] syncGroupNames;
    private final ParameterTable params;
    private final String[] clipNames;
    /**
     * Every per-bone table this graph needs, in slot order — a layered blend's branch filter or
     * blend mask, a transition's blend profile. Unexpanded: a table is bone <i>names</i> until a
     * skeleton turns up, and an asset reference until {@code AnimGraphBinding} resolves it.
     */
    private final BlendProfileSlot[] profileSlots;
    private final CachedPoseDef[] caches;
    private final int stateSlotCount;
    private final int maxExprRegs;
    /**
     * Editor-node uuid → debug-weight slot, empty unless the graph was compiled with debug info
     * (see {@code AnimGraphCompiler.compile(ir, debugInfo)}). This is the only bridge from an
     * edit-time graph element back to its compiled node, and it is what the data-flow overlay
     * on the wires reads.
     */
    private final Map<UUID, Integer> debugSlots;
    /** How clip root motion is treated by every player in this graph (blueprint-level). */
    private final RootMotionMode rootMotionMode;

    public CompiledAnimGraph(Map<String, AnimNode> roots, Map<String, IRLayer> layers, String[] syncGroupNames,
                             ParameterTable params, String[] clipNames,
                             BlendProfileSlot[] profileSlots, CachedPoseDef[] caches, int stateSlotCount,
                             int maxExprRegs,
                             Map<UUID, Integer> debugSlots, RootMotionMode rootMotionMode) {
        if (!roots.containsKey(MAIN_ROOT)) {
            throw new IllegalArgumentException("compiled graph must contain the '" + MAIN_ROOT + "' root");
        }
        // insertion order matters only for reproducible diagnostics, but it costs nothing to keep
        this.roots = Collections.unmodifiableMap(new LinkedHashMap<>(roots));
        this.layers = Collections.unmodifiableMap(new LinkedHashMap<>(layers));
        this.syncGroupNames = syncGroupNames.clone();
        this.params = params;
        this.clipNames = clipNames.clone();
        this.profileSlots = profileSlots.clone();
        this.caches = caches.clone();
        this.stateSlotCount = stateSlotCount;
        this.maxExprRegs = maxExprRegs;
        this.debugSlots = Map.copyOf(debugSlots);
        this.rootMotionMode = rootMotionMode;
    }

    public RootMotionMode rootMotionMode() {
        return rootMotionMode;
    }

    /** @return the debug-weight slot of the node compiled from that editor element, or {@code -1}. */
    public int debugSlot(UUID editorNodeUid) {
        Integer slot = debugSlots.get(editorNodeUid);
        return slot == null ? -1 : slot;
    }

    public int debugSlotCount() {
        return debugSlots.size();
    }

    public AnimNode mainRoot() {
        return roots.get(MAIN_ROOT);
    }

    /** A root by name ({@link #MAIN_ROOT} or a layer name), or {@code null}. */
    @org.jetbrains.annotations.Nullable
    public AnimNode root(String name) {
        return roots.get(name);
    }

    /**
     * Every root of this graph — the main tree plus one per declared layer. What every traversal
     * that used to say {@code mainRoot()} has to walk: a clip, blend space, sync group or state
     * slot living only inside a layer is otherwise never bound and never allocated.
     */
    public java.util.Collection<AnimNode> roots() {
        return roots.values();
    }

    /**
     * {@link #roots()} plus the root of every pose cache — <b>every subtree that runs</b>. What a
     * walk that asks "what is in this graph" has to cover: a state machine, blend space or sync
     * group behind a Save Cached Pose is reached by no other root, and a walk over {@link #roots()}
     * alone reported a graph whose locomotion lives in a cache as having no state machine at all
     * (the sword character's, once its locomotion was cached to feed an upper-body layer).
     */
    public List<AnimNode> allRoots() {
        List<AnimNode> all = new java.util.ArrayList<>(roots.values());
        for (CachedPoseDef cache : caches) {
            all.add(cache.root());
        }
        return all;
    }

    /** The layers this blueprint declares, i.e. what another blueprint could link to. */
    public java.util.Set<String> layerNames() {
        return layers.keySet();
    }

    @org.jetbrains.annotations.Nullable
    public IRLayer layer(String name) {
        return layers.get(name);
    }

    /** The input pose port names of a declared layer, or an empty list when there is no such layer. */
    public List<String> layerInputs(String name) {
        IRLayer layer = layers.get(name);
        return layer == null ? List.of() : layer.inputs();
    }

    public int syncGroupCount() {
        return syncGroupNames.length;
    }

    /** The authored name of a sync group index, or {@code ""} for an index nothing named. */
    public String syncGroupName(int group) {
        return group >= 0 && group < syncGroupNames.length ? syncGroupNames[group] : "";
    }

    /** @return the index of the group with that name, or {@code -1}. */
    public int syncGroupIndex(String name) {
        for (int i = 0; i < syncGroupNames.length; i++) {
            if (syncGroupNames[i].equals(name)) {
                return i;
            }
        }
        return -1;
    }

    public ParameterTable params() {
        return params;
    }

    public int clipCount() {
        return clipNames.length;
    }

    public String clipName(int slot) {
        return clipNames[slot];
    }

    public int profileCount() {
        return profileSlots.length;
    }

    public BlendProfileSlot profileSlot(int index) {
        return profileSlots[index];
    }

    public int cacheCount() {
        return caches.length;
    }

    public CachedPoseDef cache(int index) {
        return caches[index];
    }

    public int stateSlotCount() {
        return stateSlotCount;
    }

    public int maxExprRegs() {
        return maxExprRegs;
    }
}

package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.StateMachineNode;
import java.util.*;
import org.jetbrains.annotations.Nullable;

/**
 * The immutable compiled form of an animation graph: skeleton-agnostic, clips referenced by name. Produced by the
 * compiler back-end from {@code IRGraph}; bound to a concrete skeleton via {@link AnimGraphBinding#bind}.
 *
 * <p>{@code roots} holds {@link #MAIN_ROOT} plus one entry per animation layer this blueprint declares. A layer root is
 * the linkable form of that layer: what another blueprint's {@code Linked Anim Layer} node evaluates when it links to
 * this one. The same layer is also compiled inline at each of this blueprint's own call sites, which gives a layer
 * called twice two independent playbacks.
 */
public final class CompiledAnimGraph {
    public static final String MAIN_ROOT = "Main";

    private final Map<String, AnimNode> roots;
    /** Layer name → its declared signature; keys match {@link #roots} minus {@link #MAIN_ROOT}. */
    private final Map<String, IRLayer> layers;
    /**
     * Sync group index → its authored name, so a linked layer's groups can be matched onto the host's by name at link
     * time: the indices are per compile, and two blueprints agree on nothing but the names (design doc 06 §7).
     */
    private final String[] syncGroupNames;

    private final ParameterTable params;
    private final String[] clipNames;
    /**
     * Every per-bone table this graph needs, in slot order — a layered blend's branch filter or blend mask, a
     * transition's blend profile. Unexpanded: bone names until a skeleton turns up, and an asset reference until
     * {@code AnimGraphBinding} resolves it.
     */
    private final BlendProfileSlot[] profileSlots;

    private final CachedPoseDef[] caches;
    private final int stateSlotCount;
    private final int maxExprRegs;
    /**
     * The bridge from an edit-time graph element back to what it compiled into — Unreal's
     * {@code FAnimBlueprintDebugData} maps ({@code NodeGuidToIndexMap} and friends), kept on every compiled graph as
     * Unreal keeps them on every generated class: a table and an int per node, which costs nothing until somebody
     * debugs an instance ({@link AnimGraphInstance#acquireDebug}).
     *
     * <p>Every copy, not the first: a layer is compiled once per place that calls it (a Main graph calling its own
     * layer, and the layer's own root a host links), and only the copy on the branch that runs has anything to say.
     * The first copy is often the frozen one. Readers pick the copy that ran this frame.
     *
     * @param slots    editor-node uuid → debug-weight slot: what the data-flow overlay on the wires reads (one per
     *                 uuid, however many copies — its weight is the hottest copy's)
     * @param nodes    editor-node uuid → every node compiled from it, for a readout of a node's own state (a sequence
     *                 player's playhead)
     * @param machines editor state uuid → every state machine it is a state of, so a state machine canvas can find
     *                 its machine from any state it draws
     */
    public record DebugInfo(
            Map<UUID, Integer> slots, Map<UUID, List<AnimNode>> nodes, Map<UUID, List<StateMachineNode>> machines) {

        public static final DebugInfo NONE = new DebugInfo(Map.of(), Map.of(), Map.of());

        public DebugInfo {
            slots = Map.copyOf(slots);
            Map<UUID, List<AnimNode>> nodeCopies = new LinkedHashMap<>();
            nodes.forEach((uid, list) -> nodeCopies.put(uid, List.copyOf(list)));
            nodes = Map.copyOf(nodeCopies);
            Map<UUID, List<StateMachineNode>> machineCopies = new LinkedHashMap<>();
            machines.forEach((uid, list) -> machineCopies.put(uid, List.copyOf(list)));
            machines = Map.copyOf(machineCopies);
        }
    }

    private final DebugInfo debug;
    /** How clip root motion is treated by every player in this graph (blueprint-level). */
    private final RootMotionMode rootMotionMode;

    public CompiledAnimGraph(
            Map<String, AnimNode> roots,
            Map<String, IRLayer> layers,
            String[] syncGroupNames,
            ParameterTable params,
            String[] clipNames,
            BlendProfileSlot[] profileSlots,
            CachedPoseDef[] caches,
            int stateSlotCount,
            int maxExprRegs,
            DebugInfo debug,
            RootMotionMode rootMotionMode) {
        this(
                roots,
                layers,
                Map.of(),
                syncGroupNames,
                params,
                clipNames,
                profileSlots,
                caches,
                stateSlotCount,
                maxExprRegs,
                debug,
                rootMotionMode);
    }

    public CompiledAnimGraph(
            Map<String, AnimNode> roots,
            Map<String, IRLayer> layers,
            Map<String, LayerBlend> layerBlends,
            String[] syncGroupNames,
            ParameterTable params,
            String[] clipNames,
            BlendProfileSlot[] profileSlots,
            CachedPoseDef[] caches,
            int stateSlotCount,
            int maxExprRegs,
            DebugInfo debug,
            RootMotionMode rootMotionMode) {
        this.layerBlends = Map.copyOf(layerBlends);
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
        this.debug = debug;
        this.rootMotionMode = rootMotionMode;
    }

    public RootMotionMode rootMotionMode() {
        return rootMotionMode;
    }

    /** @return the debug-weight slot of the node compiled from that editor element, or {@code -1}. */
    public int debugSlot(UUID editorNodeUid) {
        Integer slot = debug.slots().get(editorNodeUid);
        return slot == null ? -1 : slot;
    }

    public int debugSlotCount() {
        return debug.slots().size();
    }

    /** Every node compiled from that editor element, in compile order; empty for none. */
    public List<AnimNode> debugNodes(UUID editorNodeUid) {
        return debug.nodes().getOrDefault(editorNodeUid, List.of());
    }

    /** Every state machine with a state compiled from that editor state node, in compile order. */
    public List<StateMachineNode> machinesOfState(UUID editorStateUid) {
        return debug.machines().getOrDefault(editorStateUid, List.of());
    }

    public AnimNode mainRoot() {
        return roots.get(MAIN_ROOT);
    }

    /** A root by name ({@link #MAIN_ROOT} or a layer name), or {@code null}. */
    @Nullable
    public AnimNode root(String name) {
        return roots.get(name);
    }

    /**
     * Every root of this graph — the main tree plus one per declared layer. What a traversal has to walk rather than
     * {@code mainRoot()}: a clip, blend space, sync group or state slot living only inside a layer is otherwise never
     * bound and never allocated.
     */
    public Collection<AnimNode> roots() {
        return roots.values();
    }

    /**
     * {@link #roots()} plus the root of every pose cache — every subtree that runs. What a walk asking "what is in this
     * graph" has to cover: a state machine, blend space or sync group behind a Save Cached Pose is reached by no other
     * root, so a graph whose locomotion is cached (to feed an upper-body layer) would otherwise seem to have no state
     * machine at all.
     */
    public List<AnimNode> allRoots() {
        List<AnimNode> all = new ArrayList<>(roots.values());
        for (CachedPoseDef cache : caches) {
            all.add(cache.root());
        }
        return all;
    }

    /** The layers this blueprint declares, i.e. what another blueprint could link to. */
    public Set<String> layerNames() {
        return layers.keySet();
    }

    @Nullable
    public IRLayer layer(String name) {
        return layers.get(name);
    }

    /**
     * How this blueprint's implementation of a layer fades when a call site switches to it or away from it;
     * {@link LayerBlend#NONE} for a layer it does not declare or never gave a fade.
     */
    public LayerBlend layerBlend(String name) {
        LayerBlend blend = layerBlends.get(name);
        return blend == null ? LayerBlend.NONE : blend;
    }

    private final Map<String, LayerBlend> layerBlends;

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

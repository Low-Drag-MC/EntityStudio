package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayerBlend;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.BindPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.BlendRequestRouting;
import com.lowdragmc.entitystudio.core.animgraph.nodes.StateMachineNode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * Makes a {@link CompiledAnimGraph}: the compiler's back end, and how Java assembles a graph without a blueprint
 * ({@code AnimBlueprints.register}). The graph is a plain {@link AnimNode} tree built with the node constructors; this
 * issues every index they take (state slot, clip slot, sync group, blend profile), declares the variables, and builds
 * state machines ({@link #stateMachine}).
 *
 * <pre>{@code
 * AnimGraphBuilder graph = new AnimGraphBuilder();
 * AnimVar.Float speed = graph.floatVar("Speed", 0f);
 * AnimNode idle = new SequencePlayerNode(graph.clipSlot("idle"), ValuePin.constant(1f), LoopMode.LOOP, 0f, AUTO);
 * AnimNode walk = new SequencePlayerNode(graph.clipSlot("walk"), speed.pin(), LoopMode.LOOP, 0f, AUTO);
 * StateMachineBuilder locomotion = graph.stateMachine("Locomotion").state("Idle", idle).state("Walk", walk);
 * locomotion.transition("Idle", "Walk").rule(ValuePin.condition(i -> speed.get(i) > 0.1f));
 * locomotion.transition("Walk", "Idle").rule(ValuePin.condition(i -> speed.get(i) <= 0.1f));
 * graph.mainRoot(new OutputPoseNode(locomotion.build(), AUTO));
 * CompiledAnimGraph compiled = graph.build();
 * }</pre>
 *
 * <p>One allocator, two front-ends: two would drift, and drift here is silent — a state slot issued twice is two nodes
 * sharing one playhead. A node given {@link #AUTO} for its slot is issued one by {@link #build}.
 *
 * <p>A pose input is non-null — pass a {@link BindPoseNode} for "nothing here", which is what the compiler substitutes
 * for an unconnected pin. {@code OutputPoseNode} is the one exception. Not thread-safe: one caller, one graph.
 */
public final class AnimGraphBuilder {

    /** A node's state slot left to {@link #build}, which issues one to every such node it reaches. */
    public static final int AUTO = -2;

    private final Map<String, Integer> clipSlots = new LinkedHashMap<>();
    private final Map<String, Integer> syncGroups = new LinkedHashMap<>();
    private final List<BlendProfileSlot> profileSlots = new ArrayList<>();
    private final List<String> cacheNames = new ArrayList<>();
    private final List<AnimNode> cacheRoots = new ArrayList<>();
    private final Map<UUID, Integer> debugSlots = new LinkedHashMap<>();
    private final Map<String, IRLayer> layers = new LinkedHashMap<>();
    private final Map<String, AnimNode> roots = new LinkedHashMap<>();

    private final List<String> variableNames = new ArrayList<>();
    private final List<VarType> variableTypes = new ArrayList<>();
    private final List<Float> variableDefaults = new ArrayList<>();

    @Nullable
    private ParameterTable prebuiltParams;

    private boolean built;
    private int stateSlots;
    private int maxExprRegs;
    private RootMotionMode rootMotionMode = RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY;
    /** Editor-node uuid → every node compiled from it; see {@link CompiledAnimGraph.DebugInfo}. */
    private final Map<UUID, List<AnimNode>> debugNodes = new LinkedHashMap<>();
    /** Editor state uuid → every machine it is a state of; see {@link CompiledAnimGraph.DebugInfo}. */
    private final Map<UUID, List<StateMachineNode>> debugMachines = new LinkedHashMap<>();

    /**
     * Every graph carries its debug tables, as Unreal keeps them on every generated class. As an editor-preview
     * option they left a body in the world undebuggable: its shared binding had no way back to its graph. What costs
     * is recording, which is per instance and off until something debugs it ({@link AnimGraphInstance#acquireDebug}).
     */
    public AnimGraphBuilder() {}

    // ---- variables -------------------------------------------------------------------------

    /**
     * Declares a variable and returns its slot in the parameter block — the index a {@code ValuePin.param} pin or an
     * {@code ExprProgram} reads, not the variable's ordinal. A variable occupies {@link VarType#width()} consecutive
     * slots.
     *
     * @return the first slot this variable owns, or {@code -1} for a reference type, which occupies none: references
     *         live in the instance's reference lane (design README §4.1), reached through
     *         {@code parameterTable().refIndexOf(name)}. -1 rather than the running total, which would be the slot of
     *         the next variable declared.
     */
    public int declareVariable(String name, VarType type) {
        if (prebuiltParams != null) {
            throw new IllegalStateException("variables were already supplied as a ParameterTable");
        }
        if (variableNames.contains(name)) {
            throw new IllegalArgumentException("duplicate variable name: " + name);
        }
        int slot = type.isReference() ? -1 : variableDefaults.size();
        variableNames.add(name);
        variableTypes.add(type);
        // one entry per slot: a vector pushes X, Y and Z, a reference pushes nothing
        for (float component : type.defaults()) {
            variableDefaults.add(component);
        }
        return slot;
    }

    public AnimVar.Float floatVar(String name, float initial) {
        int slot = declareVariable(name, VarType.FLOAT);
        variableDefaults.set(slot, initial);
        return new AnimVar.Float(name, slot);
    }

    public AnimVar.Int intVar(String name, int initial) {
        int slot = declareVariable(name, VarType.INT);
        variableDefaults.set(slot, (float) initial);
        return new AnimVar.Int(name, slot);
    }

    public AnimVar.Bool boolVar(String name, boolean initial) {
        int slot = declareVariable(name, VarType.BOOL);
        variableDefaults.set(slot, initial ? 1f : 0f);
        return new AnimVar.Bool(name, slot);
    }

    public AnimVar.Vector vectorVar(String name, float x, float y, float z) {
        int slot = declareVariable(name, VarType.VECTOR);
        variableDefaults.set(slot, x);
        variableDefaults.set(slot + 1, y);
        variableDefaults.set(slot + 2, z);
        return new AnimVar.Vector(name, slot);
    }

    /**
     * Supplies the whole variable table at once, for a front-end that has already validated one
     * (the blueprint compiler reports duplicates as compile errors rather than throwing).
     */
    public void parameters(ParameterTable table) {
        if (!variableNames.isEmpty()) {
            throw new IllegalStateException("variables were already declared one at a time");
        }
        this.prebuiltParams = table;
    }

    /** The table as it stands, so a caller can resolve a name to a slot before {@link #build}. */
    public ParameterTable parameterTable() {
        if (prebuiltParams != null) {
            return prebuiltParams;
        }
        float[] defaults = new float[variableDefaults.size()];
        for (int i = 0; i < defaults.length; i++) {
            defaults[i] = variableDefaults.get(i);
        }
        return new ParameterTable(
                variableNames.toArray(new String[0]), variableTypes.toArray(new VarType[0]), defaults);
    }

    // ---- slot allocation -------------------------------------------------------------------

    /**
     * Call once per node. Two nodes given the same slot share one piece of per-instance state (one playhead for two
     * players), and nothing reports it at run time; {@link #build} checks for it instead.
     */
    public int nextStateSlot() {
        return stateSlots++;
    }

    /** The slot this clip reference occupies, interning it on first use. */
    public int clipSlot(String clipRef) {
        return clipSlots.computeIfAbsent(clipRef, k -> clipSlots.size());
    }

    /** The index of a sync group by name, or {@code -1} for the empty name (= unsynced). */
    public int syncGroup(String name) {
        return name.isEmpty() ? -1 : syncGroups.computeIfAbsent(name, key -> syncGroups.size());
    }

    /**
     * Adds a per-bone table and returns its index. Not interned, unlike clips and sync groups: a slot is expanded
     * against a skeleton into its own weight array, and an inline branch filter has no name to intern by.
     */
    public int profileSlot(BlendProfileSlot slot) {
        profileSlots.add(slot);
        return profileSlots.size() - 1;
    }

    /**
     * Reserves a pose cache and returns its index. The root is supplied later via
     * {@link #cacheRoot}, because a cache is usually reserved when its <i>reader</i> is compiled
     * and filled when its writer is.
     */
    public int reserveCache(String name) {
        cacheNames.add(name);
        cacheRoots.add(null);
        return cacheNames.size() - 1;
    }

    public void cacheRoot(int index, AnimNode root) {
        cacheRoots.set(index, root);
    }

    /**
     * Widens the expression scratch space to fit a program that needs {@code regCount} registers. The register array
     * is allocated once per instance at the maximum over the graph's programs, so every program compiled into it must
     * be declared here. One that is not runs past the end of the array — or, when it happens to fit, works until a
     * longer program is edited out.
     */
    public void noteExprRegisters(int regCount) {
        maxExprRegs = Math.max(maxExprRegs, regCount);
    }

    /**
     * Binds a compiled node to the editor element it came from. The same element compiled twice (an
     * inline layer called from two places) shares one slot, whose weight is the larger of the two.
     */
    public void assignDebugSlot(UUID editorNodeUid, @Nullable AnimNode node) {
        if (node == null) {
            return;
        }
        debugNodes.computeIfAbsent(editorNodeUid, uid -> new ArrayList<>()).add(node);
        Integer existing = debugSlots.get(editorNodeUid);
        if (existing != null) {
            node.assignDebugSlot(existing);
            return;
        }
        int slot = debugSlots.size();
        debugSlots.put(editorNodeUid, slot);
        node.assignDebugSlot(slot);
    }

    /** Says which machine an editor state became a state of — every one, when it was compiled twice. */
    public void assignDebugMachine(UUID editorStateUid, StateMachineNode machine) {
        debugMachines.computeIfAbsent(editorStateUid, uid -> new ArrayList<>()).add(machine);
    }

    // ---- structure -------------------------------------------------------------------------

    public void root(String name, AnimNode node) {
        roots.put(name, node);
    }

    public void mainRoot(AnimNode node) {
        roots.put(CompiledAnimGraph.MAIN_ROOT, node);
    }

    /** Declares a linkable animation layer. The body is a root registered under the same name. */
    public void layer(IRLayer layer) {
        layers.put(layer.name(), layer);
        IRLayerBlend blend = layer.blend();
        if (!blend.isNone()) {
            layerBlends.put(
                    layer.name(),
                    new LayerBlend(
                            blend.blendInTime(),
                            transitionProfile(blend.blendInProfile()),
                            blend.blendOutTime(),
                            transitionProfile(blend.blendOutProfile())));
        }
    }

    /** A layer fade's profile slot, −1 for none; a slot only when one is named, as a blend list's. */
    private int transitionProfile(String name) {
        return name.isEmpty() ? -1 : profileSlot(BlendProfileSlot.named(name, BlendProfileSlot.Usage.TRANSITION));
    }

    private final Map<String, LayerBlend> layerBlends = new LinkedHashMap<>();

    public void rootMotionMode(RootMotionMode mode) {
        this.rootMotionMode = mode;
    }

    /** A state machine of this graph; {@link StateMachineBuilder#build} makes its node. */
    public StateMachineBuilder stateMachine(String name) {
        return new StateMachineBuilder(this, name);
    }

    // ---- build -----------------------------------------------------------------------------

    /**
     * @throws IllegalStateException when a state slot was handed to more than one node, or a node carries a slot this
     *         builder never issued. Both are silent at run time (a shared playhead; a neighbour's state or a read off
     *         the end of the array), so they are caught here, where the caller still exists.
     */
    public CompiledAnimGraph build() {
        if (built) {
            // two graphs off one builder would share their node objects, which address per-instance
            // state by slot number, so one graph's instances would silently write over the other's
            throw new IllegalStateException("this builder has already produced a graph; use a new one");
        }
        built = true;
        issueAutoSlots();
        String[] clipNames = new String[clipSlots.size()];
        for (Map.Entry<String, Integer> entry : clipSlots.entrySet()) {
            clipNames[entry.getValue()] = entry.getKey();
        }
        String[] syncGroupNames = new String[syncGroups.size()];
        for (Map.Entry<String, Integer> entry : syncGroups.entrySet()) {
            syncGroupNames[entry.getValue()] = entry.getKey();
        }
        CachedPoseDef[] caches = new CachedPoseDef[cacheNames.size()];
        for (int i = 0; i < caches.length; i++) {
            AnimNode cacheRoot = cacheRoots.get(i);
            // a cache nobody wrote still has to evaluate to something; the reader is already
            // compiled and pointing at this index
            caches[i] = new CachedPoseDef(cacheNames.get(i), cacheRoot == null ? new BindPoseNode() : cacheRoot);
        }
        CompiledAnimGraph graph = new CompiledAnimGraph(
                roots,
                layers,
                layerBlends,
                syncGroupNames,
                parameterTable(),
                clipNames,
                profileSlots.toArray(new BlendProfileSlot[0]),
                caches,
                stateSlots,
                maxExprRegs,
                new CompiledAnimGraph.DebugInfo(debugSlots, debugNodes, debugMachines),
                rootMotionMode);
        checkStateSlots(graph);
        BlendRequestRouting.route(graph);
        return graph;
    }

    private void issueAutoSlots() {
        List<AnimNode> tops = new ArrayList<>(roots.values());
        for (AnimNode cacheRoot : cacheRoots) {
            if (cacheRoot != null) {
                tops.add(cacheRoot);
            }
        }
        for (AnimNode top : tops) {
            top.visitSubtree(node -> {
                if (node.stateSlot() == AUTO) {
                    node.assignStateSlot(nextStateSlot());
                }
            });
        }
    }

    private void checkStateSlots(CompiledAnimGraph graph) {
        Set<Integer> seen = new HashSet<>();
        List<String> problems = new ArrayList<>();
        for (AnimNode root : graph.allRoots()) {
            root.visitSubtree(node -> {
                int slot = node.stateSlot();
                if (slot < 0) {
                    return; // stateless, and there are many
                }
                if (slot >= stateSlots) {
                    problems.add(node.getClass().getSimpleName() + " carries state slot " + slot
                            + ", which this builder never issued (" + stateSlots + " issued)");
                } else if (!seen.add(slot)) {
                    problems.add(node.getClass().getSimpleName() + " shares state slot " + slot + " with another node");
                }
            });
        }
        if (!problems.isEmpty()) {
            throw new IllegalStateException("state slots are not one per node: " + problems);
        }
    }
}

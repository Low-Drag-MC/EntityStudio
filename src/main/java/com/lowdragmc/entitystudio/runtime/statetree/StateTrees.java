package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompilerLog;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/**
 * State trees made in Java, named by id wherever a state tree file would be: a State Tree component, a Linked Asset
 * state, a script's Set State Tree.
 *
 * <p>Written with {@link StateTreeEditorData}, the model the editor edits: {@code addSubTree} / {@code addChildState},
 * {@code addTask} / {@code addEnterCondition} / {@code addTransition}, {@code rootParameters} and
 * {@code addPropertyBinding}, with the task, condition and evaluator classes registered in {@code StateTreeNodeTypes}.
 *
 * <pre>{@code
 * StateTreeEditorData tree = new StateTreeEditorData();
 * tree.schema = new StateTreeComponentSchema();
 * StateTreeEditorState root = tree.addSubTree("Root");
 * StateTreeEditorState idle = root.addChildState("Idle");
 * StateTreeEditorState chase = root.addChildState("Chase");
 * idle.addTask(new StateTreeDelayTask());
 * idle.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, chase);
 * StateTrees.register(ResourceLocation.fromNamespaceAndPath("mymod", "guard"), tree);
 * }</pre>
 *
 * <p>Registered as the asset it would be saved as, and compiled from it as a file is, once per side and again when a
 * tree it links changes: one path from what was written to what runs. So a node keeps the fields the editor saves
 * ({@code @Configurable} / {@code @Persisted}), and the tree is listed in the editor's registered folder and opens
 * there read-only, as a tree an author drew.
 */
public final class StateTrees {

    private static final AssetRegistry<CompoundTag> REGISTRY = AssetRegistry.of(ESAssetKinds.STATE_TREE);

    private StateTrees() {}

    /**
     * Checked as it is registered — what it would be saved as, read back and compiled, the trees registered before it
     * linkable — and refused with the reasons when it would not run as written. {@code tree} itself is not changed.
     * Registering twice under one id keeps the first.
     *
     * @throws IllegalArgumentException when it does not compile, validation would drop a binding, a node or a state
     *     (a field that does not exist, what the schema forbids), or a node is of a class {@code StateTreeNodeTypes}
     *     does not know
     */
    public static void register(String id, StateTreeEditorData tree) {
        if (REGISTRY.has(id)) {
            return;
        }
        CompoundTag asset;
        try {
            asset = StateTreeCodec.write(tree);
        } catch (IllegalStateException unregisteredNode) {
            throw new IllegalArgumentException(
                    "the state tree '" + id + "': " + unregisteredNode.getMessage(), unregisteredNode);
        }
        StateTreeEditorData runs = StateTreeCodec.read(asset);
        int states = states(runs);
        int nodes = nodes(runs);
        int bindings = runs.bindings.size();
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        StateTree compiled = StateTreeAssetCompiler.compile(id, runs, log);
        if (compiled == null || log.count(StateTreeCompilerLog.Severity.ERROR) > 0) {
            throw new IllegalArgumentException("the state tree '" + id + "' does not compile: " + log);
        }
        if (states(runs) != states || nodes(runs) != nodes || runs.bindings.size() != bindings) {
            throw new IllegalArgumentException("the state tree '" + id + "' would lose "
                    + (states - states(runs)) + " state(s), " + (nodes - nodes(runs)) + " node(s) and "
                    + (bindings - runs.bindings.size()) + " binding(s) to validation: " + log);
        }
        REGISTRY.register(id, asset);
    }

    public static void register(ResourceLocation id, StateTreeEditorData tree) {
        register(id.toString(), tree);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    public static boolean has(String ref) {
        return REGISTRY.has(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }

    private static int states(StateTreeEditorData tree) {
        int count = 0;
        Deque<StateTreeEditorState> open = new ArrayDeque<>(tree.subTrees);
        while (!open.isEmpty()) {
            count++;
            open.addAll(open.pop().children);
        }
        return count;
    }

    private static int nodes(StateTreeEditorData tree) {
        int count = tree.evaluators.size() + tree.globalTasks.size();
        Deque<StateTreeEditorState> open = new ArrayDeque<>(tree.subTrees);
        while (!open.isEmpty()) {
            StateTreeEditorState state = open.pop();
            count += state.enterConditions.size() + state.tasks.size() + state.considerations.size();
            count += state.singleTask == null ? 0 : 1;
            for (StateTreeEditorTransition transition : state.transitions) {
                count += transition.conditions.size();
            }
            open.addAll(state.children);
        }
        return count;
    }
}

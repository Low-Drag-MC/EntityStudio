package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompilerLog;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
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
 * tree it links changes: one path from what was written to what runs. So it is listed in the editor's registered
 * folder and opens there read-only, as a tree an author drew.
 */
public final class StateTrees {

    private static final AssetRegistry<CompoundTag> REGISTRY = AssetRegistry.of(ESAssetKinds.STATE_TREE);

    private StateTrees() {}

    /**
     * Checked as it is registered, as an author's tree is checked as it is saved, and refused with the reasons when it
     * would not run as written. Registering twice under one id keeps the first.
     *
     * @throws IllegalArgumentException when it does not compile, a binding names nothing (the editor would drop it),
     *     or a node is of a class {@code StateTreeNodeTypes} does not know
     */
    public static void register(String id, StateTreeEditorData tree) {
        int bindings = tree.bindings.size();
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        StateTree compiled = StateTreeAssetCompiler.compile(id, tree, log);
        if (compiled == null || log.count(StateTreeCompilerLog.Severity.ERROR) > 0) {
            throw new IllegalArgumentException("the state tree '" + id + "' does not compile: " + log);
        }
        if (tree.bindings.size() != bindings) {
            throw new IllegalArgumentException("the state tree '" + id + "' binds " + (bindings - tree.bindings.size())
                    + " field(s) that do not exist: " + log);
        }
        CompoundTag asset;
        try {
            asset = StateTreeCodec.write(tree);
        } catch (IllegalStateException unregisteredNode) {
            throw new IllegalArgumentException(
                    "the state tree '" + id + "': " + unregisteredNode.getMessage(), unregisteredNode);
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
}

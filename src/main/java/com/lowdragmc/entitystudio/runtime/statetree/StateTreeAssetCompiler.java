package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeAssets;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompiler;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompilerLog;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorValidation;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;

/**
 * <b>A state tree asset, compiled</b> — how {@code ESAssetKinds.COMPILED_STATE_TREE} is derived: once per asset instance and
 * side, shared by every body running it, as Unreal's {@code UStateTree} holds its compiled arrays once. A save over the
 * asset is a new instance and so a new compile; a failed compile is cached too, so its reasons are said once.
 *
 * <p>The trees its Linked Asset states name are found in the same side's library ({@link #linked}), at compile time and each
 * time such a state is entered — so a linked asset saved again is picked up (doc 52 §4.19.2).
 */
public final class StateTreeAssetCompiler {

    /** The references being compiled on this thread — what a loop of linked assets runs into. */
    private static final ThreadLocal<ArrayDeque<String>> COMPILING = ThreadLocal.withInitial(ArrayDeque::new);

    private StateTreeAssetCompiler() {
    }

    /** The compiled tree, named by its reference for messages, or null when it does not compile — said, with the reasons. */
    @Nullable
    public static StateTree compile(String ref, CompoundTag asset) {
        StateTreeEditorData data;
        try {
            data = StateTreeCodec.read(asset);
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.warn("[es] the state tree '{}' could not be read", ref, e);
            return null;
        }
        data.ref = ref;
        ESAssets library = ESAssets.deriving();
        data.assets = library == null ? StateTreeAssets.NONE : linked -> linked(library, ref, linked);
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        StateTree tree;
        COMPILING.get().push(ref);
        try {
            // validated first, as Unreal's compile is and as the editor's is: a binding that no longer resolves (a node's
            // field renamed by a mod update) dropped here too, so what the editor shows compiling is what runs
            StateTreeEditorValidation.validate(data);
            tree = new StateTreeCompiler(log).compile(data);
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.warn("[es] the state tree '{}' did not compile: {}", ref, log, e);
            return null;
        } finally {
            COMPILING.get().pop();
        }
        if (tree == null) {
            EntityStudio.LOGGER.warn("[es] the state tree '{}' did not compile: {}", ref, log);
            return null;
        }
        if (log.count(StateTreeCompilerLog.Severity.WARNING) > 0) {
            EntityStudio.LOGGER.warn("[es] the state tree '{}' compiled with warnings: {}", ref, log);
        }
        tree.setName(ref);
        return tree;
    }

    /**
     * The tree the asset {@code linked} compiles to on this side now — none while it is being compiled further up this
     * thread, a loop of linked assets: Unreal's compiler manager says so and goes on ({@code StateTreeCompilerManager.cpp:573});
     * its runtime refuses to enter the loop.
     */
    @Nullable
    private static StateTree linked(ESAssets library, String from, String linked) {
        if (COMPILING.get().contains(linked)) {
            EntityStudio.LOGGER.warn("[es] Circular dependency detected while processing {} and {}.", from, linked);
            return null;
        }
        return library.get(ESAssetKinds.COMPILED_STATE_TREE, linked);
    }
}

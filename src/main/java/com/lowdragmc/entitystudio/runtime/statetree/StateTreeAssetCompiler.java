package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompiler;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompilerLog;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorValidation;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A state tree asset, compiled</b> — how {@code ESAssetKinds.COMPILED_STATE_TREE} is derived: once per asset instance and
 * side, shared by every body running it, as Unreal's {@code UStateTree} holds its compiled arrays once. A save over the
 * asset is a new instance and so a new compile; a failed compile is cached too, so its reasons are said once.
 */
public final class StateTreeAssetCompiler {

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
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        StateTree tree;
        try {
            // validated first, as Unreal's compile is and as the editor's is: a binding that no longer resolves (a node's
            // field renamed by a mod update) dropped here too, so what the editor shows compiling is what runs
            StateTreeEditorValidation.validate(data);
            tree = new StateTreeCompiler(log).compile(data);
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.warn("[es] the state tree '{}' did not compile: {}", ref, log, e);
            return null;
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
}

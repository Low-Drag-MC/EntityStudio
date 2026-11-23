package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompiler;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompilerLog;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorValidation;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchemas;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStructs;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import java.util.ArrayDeque;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * A state tree asset, compiled — how {@code ESAssetKinds.COMPILED_STATE_TREE} is derived: once per asset instance and
 * side, shared by every body running it, as Unreal's {@code UStateTree} holds its compiled arrays once. A save over the
 * asset is a new instance and so a new compile; a failed compile is cached too, so its reasons are said once.
 *
 * <p>The trees its Linked Asset states name are found in the same side's library ({@link #linked}), at compile time and each
 * time such a state is entered — so a linked asset saved again is picked up (doc 52 §4.19.2).
 */
public final class StateTreeAssetCompiler {

    /** The references being compiled on this thread — what a loop of linked assets runs into. */
    private static final ThreadLocal<ArrayDeque<String>> COMPILING = ThreadLocal.withInitial(ArrayDeque::new);

    private StateTreeAssetCompiler() {}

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
            tree = compile(ref, data, log);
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
        return tree;
    }

    /**
     * The one path from a tree as edited to one that runs, an asset's and one Java made alike ({@code StateTrees}):
     * validated first, as Unreal's compile is and as the editor's is — a binding that no longer resolves (a node's
     * field renamed by a mod update) dropped here too, so what the editor shows compiling is what runs. Linked assets
     * are found in the library deriving it, outside one among the trees registered from Java. Null when it does not
     * compile, said in {@code log}.
     */
    @Nullable
    public static StateTree compile(String ref, StateTreeEditorData data, StateTreeCompilerLog log) {
        data.ref = ref;
        ESAssets deriving = ESAssets.deriving();
        ESAssets library = deriving == null ? ESAssets.NONE : deriving;
        data.assets = linked -> linked(library, ref, linked);
        StateTree tree;
        COMPILING.get().push(ref);
        try {
            StateTreeEditorValidation.validate(data);
            tree = new StateTreeCompiler(log).compile(data);
        } finally {
            COMPILING.get().pop();
        }
        if (tree != null) {
            tree.setName(ref);
        }
        return tree;
    }

    /**
     * The tree the asset {@code linked} compiles to on this side now. Asked as a tree compiles, it is depended on
     * ({@link #readsTheSame}): the tree is compiled again once that one reads otherwise. One being compiled further up this
     * thread — a loop of linked assets — is said, as Unreal's compiler manager says it and goes on, and is handed over as it
     * last compiled (none the first time, {@link ESAssets#dependency}), as Unreal's compile reads the linked asset as it
     * is: depended on all the same, this tree compiles again once that one is done. A tree linking itself does not compile.
     */
    @Nullable
    private static StateTree linked(ESAssets library, String from, String linked) {
        if (COMPILING.get().contains(linked)) {
            EntityStudio.LOGGER.warn("[es] Circular dependency detected while processing {} and {}.", from, linked);
            if (linked.equals(from)) {
                // refused by the compiler, which says why: nothing of it to read
                return null;
            }
        }
        return library.dependency(ESAssetKinds.COMPILED_STATE_TREE, linked, StateTreeAssetCompiler::readsTheSame);
    }

    /**
     * Whether a tree compiled reads {@code now} as it read {@code was} of a tree it links — its schema's class (the
     * compiler's checks) and its root parameters, laid out the same with the same values (its Linked Asset state's
     * parameters are made of them), each compared as Unreal's {@code Identical} ({@link StateTreeStructs#valueEquals}): each
     * compile makes its values anew. Unreal's linking state follows the linked asset's every compile and the tree compiles
     * again once its data says something else (its compiler manager's {@code CompileIfNeededSynchronously}). Anything else
     * of the linked tree is read as the state is entered, so a save of it that changes none of this compiles nothing again
     * and restarts no tree running.
     */
    private static boolean readsTheSame(StateTree was, StateTree now) {
        if (StateTreeSchemas.classOf(was) != StateTreeSchemas.classOf(now)
                || !was.defaultParameters().sameStruct(now.defaultParameters())) {
            return false;
        }
        List<StateTreePropertyBag.Entry> before = was.defaultParameters().entries();
        List<StateTreePropertyBag.Entry> after = now.defaultParameters().entries();
        for (int i = 0; i < before.size(); i++) {
            if (!StateTreeStructs.valueEquals(
                    before.get(i).value(), after.get(i).value())) {
                return false;
            }
        }
        return true;
    }
}

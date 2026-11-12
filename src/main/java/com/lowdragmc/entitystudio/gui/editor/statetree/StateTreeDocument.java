package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeAssets;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompiler;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompilerLog;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorValidation;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchema;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponentSchema;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>An {@code es_state_tree} while an author edits it</b> — the edited tree (Unreal's {@code UStateTreeEditorData}) with the
 * editor's own bookkeeping: its version, which the dirty flag and the compile status are measured against; the selected
 * states (Unreal's view-model selection — ids, so an undo that rebuilds the tree keeps it, and no undo step of its own); and
 * what the last compile said.
 */
public final class StateTreeDocument {

    /** Unreal's toolbar compile icon ({@code StateTreeEditorMode.cpp:210-236}) — there is no warning state. */
    public enum CompileStatus {
        /** Edited since it was last compiled. */
        UNKNOWN,
        ERROR,
        GOOD
    }

    /**
     * Where the trees its Linked Asset states name are found while it is edited — the client's library, which is the
     * editor's: each as compiled from what is saved of it (D12 — Unreal's state follows the other asset's last compile).
     * ⚠️ Not the server's, as a node's graph payload is: a compile there from this thread holds that library's lock on the
     * tree while it asks for the trees it links, and the server thread compiling the other side of a loop of linked trees
     * holds theirs.
     */
    private static final StateTreeAssets LIBRARY = ref -> ESAssets.client().get(ESAssetKinds.COMPILED_STATE_TREE, ref);

    public final boolean writable;
    /** The asset's reference, null for a tree no asset holds. */
    @Nullable
    private String ref;

    private StateTreeEditorData data;
    private int version;
    private int compiledVersion = Integer.MIN_VALUE;
    private boolean compiledOk;
    /** What the last compile made, null when it failed — Unreal's asset holds its last compiled data the same way. */
    @Nullable
    private StateTree compiled;

    private List<StateTreeCompilerLog.Message> messages = List.of();
    private final LinkedHashSet<UUID> selection = new LinkedHashSet<>();
    private final List<Runnable> changeListeners = new ArrayList<>();
    private final List<Runnable> reloadListeners = new ArrayList<>();
    private final List<Runnable> selectionListeners = new ArrayList<>();
    private final List<Runnable> compileListeners = new ArrayList<>();

    private StateTreeDocument(CompoundTag payload, boolean writable, @Nullable String ref) {
        this.writable = writable;
        this.ref = ref;
        this.data = read(payload);
        StateTreeEditorValidation.validate(data);
    }

    /** The asset {@code ref}'s payload, as an editor reads it. */
    public static StateTreeDocument fromPayload(CompoundTag payload, boolean writable, @Nullable String ref) {
        return new StateTreeDocument(payload, writable, ref);
    }

    /**
     * A payload as the tree it holds, told which asset it is and where the trees it links are found — what its validation
     * and its compile ask: every tree the document reads (Unreal's editor data has its asset as its outer).
     */
    private StateTreeEditorData read(CompoundTag payload) {
        StateTreeEditorData read = StateTreeCodec.read(payload);
        read.ref = ref;
        read.assets = LIBRARY;
        return read;
    }

    /** The asset moved — renamed — to {@code ref}. */
    void setRef(@Nullable String ref) {
        this.ref = ref;
        data.ref = ref;
    }

    /**
     * What a new asset holds — Unreal's factory ({@code StateTreeFactory.cpp:119-149}): the schema picked, and one top state
     * named Root.
     */
    public static CompoundTag newPayload(StateTreeSchema schema) {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = schema;
        data.addRootState();
        return StateTreeCodec.write(data);
    }

    /** A new asset of the built-in kind ({@code es:component}). */
    public static CompoundTag newPayload() {
        return newPayload(new StateTreeComponentSchema());
    }

    public StateTreeEditorData data() {
        return data;
    }

    public int version() {
        return version;
    }

    /** The whole asset payload — what Save writes and the runtime compiles. */
    public CompoundTag toPayload() {
        return StateTreeCodec.write(data);
    }

    // ---- edits ----

    /** After an edit: Unreal's {@code UpdateAsset} — the tree validated — and everyone told. */
    public void changed() {
        StateTreeEditorValidation.validate(data);
        version++;
        changeListeners.forEach(Runnable::run);
    }

    /** What the whole tree is now — what an undo step goes back to. */
    public CompoundTag snapshot() {
        return StateTreeCodec.write(data);
    }

    /**
     * Back to a snapshot: every panel rebuilt, the selection kept by id. Which rows are open is not part of the history — the
     * states that are still there stay open or closed as they are (Unreal's view never closes a row on an undo).
     */
    public void restore(CompoundTag snapshot) {
        Map<UUID, Boolean> open = new HashMap<>();
        data.forEachState(state -> open.put(state.id, state.expanded));
        data = read(snapshot);
        data.forEachState(state -> {
            Boolean was = open.get(state.id);
            if (was != null) {
                state.expanded = was;
            }
        });
        StateTreeEditorValidation.validate(data);
        version++;
        reloadListeners.forEach(Runnable::run);
        changeListeners.forEach(Runnable::run);
    }

    /**
     * Everything shown again from the tree as it is, after something it is made from changed under it — an asset a node is
     * made from saved: validated, and every panel made again as after an undo (Unreal's reinstanced node objects are new
     * objects to its panels).
     */
    public void reload() {
        StateTreeEditorValidation.validate(data);
        version++;
        reloadListeners.forEach(Runnable::run);
        changeListeners.forEach(Runnable::run);
    }

    public void onChanged(Runnable listener) {
        changeListeners.add(listener);
    }

    public void onReloaded(Runnable listener) {
        reloadListeners.add(listener);
    }

    // ---- compiling ----

    /**
     * Unreal's manual compile ({@code StateTreeEditorMode.cpp:421-474}): the tree as it would be saved — read back from its
     * payload, so what compiles is what the game will — and what the compiler said kept for the Compiler Results.
     *
     * @return whether it compiled
     */
    public boolean compile() {
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        StateTree tree;
        try {
            // validated first, as Unreal's compile is (StateTreeCompilerManager.cpp:348) and the game's: a tree it
            // links
            // saved a moment ago, not yet followed here, is read as it is now
            StateTreeEditorData compiling = read(toPayload());
            StateTreeEditorValidation.validate(compiling);
            tree = new StateTreeCompiler(log).compile(compiling);
        } catch (RuntimeException e) {
            log.error("", "The compiler failed: " + e);
            tree = null;
        }
        compiledOk = tree != null;
        compiled = tree;
        compiledVersion = version;
        messages = List.copyOf(log.messages());
        compileListeners.forEach(Runnable::run);
        return compiledOk;
    }

    public CompileStatus compileStatus() {
        if (compiledVersion != version) {
            return CompileStatus.UNKNOWN;
        }
        return compiledOk ? CompileStatus.GOOD : CompileStatus.ERROR;
    }

    public List<StateTreeCompilerLog.Message> messages() {
        return messages;
    }

    /**
     * The tree the last compile made — what the tick marks and Statistics read (Unreal reads the asset's compiled data, behind
     * any edit since) — or null when there is none or it failed.
     */
    @Nullable
    public StateTree compiled() {
        return compiled;
    }

    public void onCompiled(Runnable listener) {
        compileListeners.add(listener);
    }

    // ---- selection ----

    /** The selected states in the order they were selected — Unreal's {@code GetSelectedStates} — those still in the tree. */
    public List<StateTreeEditorState> selectedStates() {
        Map<UUID, StateTreeEditorState> byId = new HashMap<>();
        data.forEachState(state -> byId.putIfAbsent(state.id, state));
        List<StateTreeEditorState> out = new ArrayList<>();
        for (UUID id : selection) {
            StateTreeEditorState state = byId.get(id);
            if (state != null) {
                out.add(state);
            }
        }
        return out;
    }

    /** The first selected state Unreal's commands act on, or null. */
    @Nullable
    public StateTreeEditorState firstSelected() {
        for (UUID id : selection) {
            StateTreeEditorState state = data.findState(id);
            if (state != null) {
                return state;
            }
        }
        return null;
    }

    public boolean isSelected(UUID id) {
        return selection.contains(id);
    }

    /** Selects {@code ids}, in their order; told only when it changed — the order too, as Unreal's {@code SetSelection}. */
    public void select(Collection<UUID> ids) {
        if (new ArrayList<>(selection).equals(new ArrayList<>(new LinkedHashSet<>(ids)))) {
            return;
        }
        selection.clear();
        selection.addAll(ids);
        selectionListeners.forEach(Runnable::run);
    }

    public void onSelectionChanged(Runnable listener) {
        selectionListeners.add(listener);
    }
}

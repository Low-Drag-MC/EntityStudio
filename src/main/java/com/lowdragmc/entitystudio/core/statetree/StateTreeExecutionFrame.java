package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * <b>One running frame of a tree</b> — Unreal's {@code FStateTreeExecutionFrame}
 * ({@code StateTreeExecutionTypes.h:982-1119}): the tree it runs, the root it started from, its active states and their
 * tasks' status bits, how far into its nodes Enter has gone ({@link #activeNodeIndex}), and — when it owns its tree's
 * evaluators and global tasks ({@link #globalFrame}) — whether those were started.
 *
 * <p>The instance data Unreal keeps in one stack lives here, per frame: the global nodes' data, and each active state's data
 * by its id (doc 52 §3.1). A frame made during a selection is "temporary" until the transition enters it.
 */
public final class StateTreeExecutionFrame {

    final StateTree tree;
    final int rootState;
    final int frameId;
    final boolean globalFrame;
    boolean haveEntered;
    final StateTreeActiveStates activeStates = new StateTreeActiveStates();
    final StateTreeTasksStatus tasksStatus;
    /** The last node Enter (or TreeStart) reached, walked back by Exit; later ones get no Exit, Tick or StateCompleted. */
    int activeNodeIndex = -1;
    /** Evaluators then global tasks, by {@link StateTree#globalInstanceIndex}; null for a frame that is not global. */
    @Nullable
    Object[] globalInstances;
    /**
     * A frame made for another root of the tree reads its globals from the frame it came from while it is selected
     * (Unreal's shared {@code GlobalInstanceIndexBase}); entering it gives them the tree's defaults again, as Unreal's
     * {@code UpdateInstanceData} does (EC:2502-2546) — the globals themselves are not restarted.
     */
    boolean borrowedGlobals;
    /** The frame a frame for another root took its "entered" mark from — it goes back there if this one is not entered. */
    @Nullable
    StateTreeExecutionFrame enteredFrom;
    /** Each state's data, by its active id. */
    final Map<Integer, StateTreeStateInstanceData> stateData = new HashMap<>();
    /**
     * Whose evaluators' and global tasks' data this frame's nodes read — its own, or for a linked subtree's frame, which has
     * none, the global frame it hangs from (Unreal's {@code GlobalInstanceDataFrameID}).
     */
    StateTreeExecutionFrame globalsFrame;
    /**
     * Where the tree's global parameters are read from: null for the run's own ({@link StateTreeInstanceData#globalParameters});
     * else a state's parameters in a frame above (Unreal's {@code GlobalParameterDataHandle} / {@code GlobalParameterDataFrameID}).
     */
    @Nullable
    StateTreeExecutionFrame globalParametersFrame;
    int globalParametersState = StateTreeStateHandle.INVALID;
    /** The parameters {@link #globalParameters} last found to be its tree's — checked once per instance. */
    @Nullable
    private StateTreePropertyBag fittingGlobalParameters;
    /**
     * Where its root's parameters are read from — its root's own, or for a linked subtree's frame the Linked state's in the
     * frame above (Unreal's {@code StateParameterDataHandle} / {@code StateParameterDataFrameID}): a subtree entered through
     * a Linked state has no parameters of its own.
     */
    StateTreeExecutionFrame rootParametersFrame;
    int rootParametersState;
    /**
     * Its tree's external data as the context running it collected it — Unreal's {@code ExternalDataBaseIndex}: set by each
     * context before it runs the frame (a tree's data is the context's to collect, once per tree), null until then.
     */
    @Nullable
    Object[] externalData;
    /** Whether its own globals' data has been told it is dropped — see {@link #dropOwnGlobals}. */
    private boolean globalsDropped;

    StateTreeExecutionFrame(StateTree tree, int rootState, int frameId, boolean globalFrame) {
        this.tree = tree;
        this.rootState = rootState;
        this.frameId = frameId;
        this.globalFrame = globalFrame;
        int frameIndex = tree.frameIndexOfRoot(rootState);
        this.tasksStatus = new StateTreeTasksStatus(frameIndex >= 0 ? tree.frameNumMasks[frameIndex] : 1);
        globalInstances = globalFrame ? defaultGlobals(tree) : null;
        globalsFrame = this;
        rootParametersFrame = this;
        rootParametersState = rootState;
    }

    /** The tree's defaults for its globals' data, each a copy. */
    private static Object[] defaultGlobals(StateTree tree) {
        Object[] globals = new Object[tree.evaluatorsNum + tree.globalTasksNum];
        for (int i = 0; i < globals.length; i++) {
            Object template = tree.defaultInstanceData[tree.globalNodeIndex(i)];
            globals[i] = template == null ? null : StateTreeStructs.copy(template);
        }
        return globals;
    }

    /**
     * Unreal's {@code MakeAndAddTemporaryFrameWithNewRoot} (EC:979-1018): a global frame for another root of the same tree,
     * taking over from {@code other} — its globals' data while selecting, and its "entered" mark, so the globals are not
     * started again (nor stopped with the old frame).
     */
    static StateTreeExecutionFrame withNewRoot(int frameId, int rootState, StateTreeExecutionFrame other) {
        StateTreeExecutionFrame frame = new StateTreeExecutionFrame(other.tree, rootState, frameId, true);
        // the globals' data the other frame reads — its own, or the global frame's a linked subtree's frame reads, as
        // Unreal's GlobalInstanceIndexBase is copied from it (EC:993)
        if (other.globalsFrame.globalInstances != null) {
            frame.globalInstances = other.globalsFrame.globalInstances;
            frame.borrowedGlobals = true;
        }
        frame.haveEntered = other.haveEntered;
        frame.enteredFrom = other;
        other.haveEntered = false;
        // the global parameters the other frame reads — a linked asset's root parameters, in a frame above (EC:996-1007)
        frame.globalParametersFrame = other.globalParametersFrame;
        frame.globalParametersState = other.globalParametersState;
        frame.externalData = other.externalData;
        return frame;
    }

    /**
     * Unreal's frame for a linked asset ({@code SelectStateInternal_LinkedAsset}, EC:7832-7853): {@code root} of
     * {@code asset}, a global frame — its evaluators and global tasks its own — whose global parameters are the Linked Asset
     * state's ({@code linkedAssetState} in {@code parent}): "Pass the linked state's parameters as global parameters to the
     * linked asset."
     */
    static StateTreeExecutionFrame linkedAsset(int frameId, StateTree asset, int root, StateTreeExecutionFrame parent,
                                               int linkedAssetState) {
        StateTreeExecutionFrame frame = new StateTreeExecutionFrame(asset, root, frameId, true);
        frame.globalParametersFrame = parent;
        frame.globalParametersState = linkedAssetState;
        return frame;
    }

    /**
     * Unreal's frame for a linked subtree ({@code SelectStateInternal_Linked}, EC:7648-7674): {@code linkedRoot} of the same
     * tree as {@code parent}, not global — its nodes read the globals and the global parameters {@code parent}'s read, and
     * its root's parameters are the Linked state's ({@code linkedState} in {@code parent}).
     */
    static StateTreeExecutionFrame linked(int frameId, int linkedRoot, StateTreeExecutionFrame parent, int linkedState) {
        StateTreeExecutionFrame frame = new StateTreeExecutionFrame(parent.tree, linkedRoot, frameId, false);
        frame.globalsFrame = parent.globalsFrame;
        frame.globalParametersFrame = parent.globalParametersFrame;
        frame.globalParametersState = parent.globalParametersState;
        frame.rootParametersFrame = parent;
        frame.rootParametersState = linkedState;
        frame.externalData = parent.externalData;
        return frame;
    }

    /** Whether it runs globals of its own — not borrowed from another frame, not a linked subtree's frame's. */
    boolean ownsGlobals() {
        return globalFrame && !borrowedGlobals && globalInstances != null;
    }

    /**
     * Its own globals' data told it is dropped — the frame is not used any more: a linked asset's left by a transition, or
     * made for a selection that was not entered. Once; nothing for globals it does not own.
     */
    void dropOwnGlobals() {
        if (ownsGlobals() && !globalsDropped) {
            globalsDropped = true;
            dropData(globalInstances);
        }
    }

    /** Whether its root's parameters are another frame's state's — a subtree entered through a Linked state. */
    boolean rootParametersElsewhere() {
        return rootParametersFrame != this;
    }

    /**
     * The parameters of {@code stateHandle} in this frame as a binding reads them — Unreal's {@code GetDataViewOrTemporary}
     * for state parameter data: its active instance's (by handle, as {@code IsActiveInstanceHandleSourceValid}), else the
     * copy made while selecting it; null when neither exists.
     */
    @Nullable
    StateTreePropertyBag parametersOf(int stateHandle, StateTreeInstanceData storage) {
        int index = activeStates.indexOfReverse(stateHandle);
        if (index >= 0) {
            StateTreeStateInstanceData data = stateData.get(activeStates.stateId(index));
            return data != null ? data.parameters : null;
        }
        return storage.temporaryParameters(frameId, stateHandle);
    }

    /** Its root's parameters — the subtree's — where {@link #rootParametersFrame} keeps them (Unreal's IDC:228-239, 282-299). */
    @Nullable
    StateTreePropertyBag rootParameters(StateTreeInstanceData storage) {
        return rootParametersFrame.parametersOf(rootParametersState, storage);
    }

    /**
     * The global parameters its nodes read — the run's, or a linked asset's root parameters in a frame above (IDC:205-226).
     * Those of a Linked Asset state made again while it runs (L.7) are still the instance it replaces until it is entered —
     * another asset's maybe: not its asset's, they are read as none, where Unreal asserts as it copies from them
     * ({@code PropertyBindingBindingCollection.cpp:1272-1273}).
     */
    @Nullable
    StateTreePropertyBag globalParameters(StateTreeInstanceData storage) {
        if (globalParametersFrame == null) {
            return storage.globalParameters;
        }
        StateTreePropertyBag parameters = globalParametersFrame.parametersOf(globalParametersState, storage);
        if (parameters != null && parameters != fittingGlobalParameters) {
            if (!parameters.sameStruct(tree.defaultParameters)) {
                return null;
            }
            fittingGlobalParameters = parameters;
        }
        return parameters;
    }

    /** Its evaluators' and global tasks' data — its own, or the global frame's it reads. */
    @Nullable
    Object[] globalsData() {
        return globalsFrame.globalInstances;
    }

    /**
     * Its "entered" mark back to the frame it was taken from: this frame is not to be entered — its selection failed, or
     * another transition's took its place. ⚠️ Not Unreal's: Unreal leaves the mark with the dropped frame (a failed
     * selection — its globals then never stopped, and started again by the next transition to the root) or stops the
     * globals it shares with the running frame (one overridden, EC:5585) — doc 52 §3.11.
     */
    void giveEnteredBack() {
        if (enteredFrom != null && haveEntered) {
            enteredFrom.haveEntered = true;
            haveEntered = false;
        }
    }

    /** The mark taken over from the frame it came from, which has it again since this frame was made. */
    void takeEnteredOver() {
        if (enteredFrom != null && !haveEntered && enteredFrom.haveEntered) {
            haveEntered = true;
            enteredFrom.haveEntered = false;
        }
    }

    /**
     * The tree's defaults for the globals again — see {@link #borrowedGlobals}.
     *
     * @return the data borrowed until now, or null when none was
     */
    @Nullable
    Object[] resetBorrowedGlobals() {
        if (!borrowedGlobals) {
            return null;
        }
        borrowedGlobals = false;
        Object[] borrowed = globalInstances;
        globalInstances = defaultGlobals(tree);
        return borrowed;
    }

    /** Whether this frame's globals are {@code data} — the same array, borrowed or its own. */
    boolean holdsGlobals(Object[] data) {
        return globalInstances == data;
    }

    /** What the nodes keep with {@code data} told it is dropped ({@link StateTreePropertyBag.Attachment#dropped}). */
    static void dropData(Object[] data) {
        for (Object instance : data) {
            if (instance instanceof StateTreePropertyBag bag && bag.attachment() != null) {
                bag.attachment().dropped();
            }
        }
    }

    /**
     * The frame is going — the tree stopped or finished: every node's data it holds is told so, its globals' (borrowed or
     * its own: telling twice is nothing) and each active state's — as Unreal's instance data is reset and its objects are
     * collected.
     */
    void dropAll() {
        if (globalInstances != null) {
            dropData(globalInstances);
        }
        dropStates();
    }

    /** Each active state's data told it is dropped — the frame left by a transition, its globals another frame's. */
    void dropStates() {
        for (StateTreeStateInstanceData data : stateData.values()) {
            dropData(data.tasks);
        }
    }

    public StateTree tree() {
        return tree;
    }

    public int frameId() {
        return frameId;
    }

    public int rootState() {
        return rootState;
    }

    public StateTreeActiveStates activeStates() {
        return activeStates;
    }

    public boolean isGlobalFrame() {
        return globalFrame;
    }

    /** The bits of a state's tasks. */
    StateTreeTasksStatus.View status(int stateHandle) {
        return tasksStatus.status(tree.states[stateHandle].completionMask);
    }

    /** The bits of the global tasks. */
    StateTreeTasksStatus.View globalStatus() {
        return tasksStatus.status(tree.globalTasksMask);
    }

    /** Whether this frame's root is {@code handle} of {@code otherTree} — Unreal's {@code HasRoot}. */
    boolean hasRoot(StateTree otherTree, int handle) {
        return tree == otherTree && rootState == handle;
    }
}

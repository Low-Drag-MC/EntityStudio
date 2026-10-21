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
    /** Evaluators then global tasks, by {@code nodeIndex − evaluatorsBegin}; null for a frame that is not global. */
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

    StateTreeExecutionFrame(StateTree tree, int rootState, int frameId, boolean globalFrame) {
        this.tree = tree;
        this.rootState = rootState;
        this.frameId = frameId;
        this.globalFrame = globalFrame;
        int frameIndex = tree.frameIndexOfRoot(rootState);
        this.tasksStatus = new StateTreeTasksStatus(frameIndex >= 0 ? tree.frameNumMasks[frameIndex] : 1);
        if (globalFrame) {
            int count = tree.evaluatorsNum + tree.globalTasksNum;
            globalInstances = new Object[count];
            for (int i = 0; i < count; i++) {
                Object template = tree.defaultInstanceData[tree.evaluatorsBegin + i];
                globalInstances[i] = template == null ? null : StateTreeStructs.copy(template);
            }
        } else {
            globalInstances = null;
        }
    }

    /**
     * Unreal's {@code MakeAndAddTemporaryFrameWithNewRoot} (EC:979-1018): a global frame for another root of the same tree,
     * taking over from {@code other} — its globals' data while selecting, and its "entered" mark, so the globals are not
     * started again (nor stopped with the old frame).
     */
    static StateTreeExecutionFrame withNewRoot(int frameId, int rootState, StateTreeExecutionFrame other) {
        StateTreeExecutionFrame frame = new StateTreeExecutionFrame(other.tree, rootState, frameId, true);
        frame.globalInstances = other.globalInstances;
        frame.borrowedGlobals = true;
        frame.haveEntered = other.haveEntered;
        frame.enteredFrom = other;
        other.haveEntered = false;
        return frame;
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
        int count = tree.evaluatorsNum + tree.globalTasksNum;
        globalInstances = new Object[count];
        for (int i = 0; i < count; i++) {
            Object template = tree.defaultInstanceData[tree.evaluatorsBegin + i];
            globalInstances[i] = template == null ? null : StateTreeStructs.copy(template);
        }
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

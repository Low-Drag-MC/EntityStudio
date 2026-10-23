package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.FinishTaskType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionFallback;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A weak handle, pinned for a while</b> — Unreal's {@code TStateTreeStrongExecutionContext}
 * ({@code StateTreeAsyncExecutionContext.h:56-232}, {@code .cpp:18-494}): what a {@link StateTreeWeakExecutionContext}
 * refers to, held for as long as this object is, with the calls a node makes between ticks. Each call checks that the
 * remembered frame, state and node are still active ({@link #getActivePathInfo}) — a state that left, a frame that ended or
 * a node not entered yet make it do nothing and say so. A read-only one throws on any write (Unreal's has no write calls).
 */
public final class StateTreeStrongExecutionContext {

    @Nullable
    private final Object owner;
    @Nullable
    private final StateTree tree;
    @Nullable
    private final StateTreeInstanceData storage;
    private final int frameId;
    private final int stateId;
    private final int nodeIndex;
    private final boolean readOnly;
    /** The weak context's selection, held while this is — Unreal's pinned {@code TemporaryStorage}. */
    @Nullable
    private final StateTreeExecutionContext.SelectStateResult temporaryStorage;

    StateTreeStrongExecutionContext(StateTreeWeakExecutionContext weak, boolean readOnly) {
        this.owner = weak.owner.get();
        this.tree = weak.tree.get();
        this.storage = weak.storage.get();
        this.frameId = weak.frameId;
        this.stateId = weak.stateId;
        this.nodeIndex = weak.nodeIndex;
        this.readOnly = readOnly;
        // pinned while this lives, if it still is — Unreal's weak pointer to it expires as the selection is let go
        StateTreeExecutionContext.SelectStateResult selection = weak.temporaryStorage.get();
        this.temporaryStorage = selection != null && !selection.released ? selection : null;
    }

    /**
     * Where the handle points now — Unreal's {@code FActivePathInfo}: the frame and its parent (if any), the state's handle
     * (invalid for a global node) and the node. A null frame means "not active any more".
     */
    public record ActivePathInfo(@Nullable StateTreeExecutionFrame frame, @Nullable StateTreeExecutionFrame parentFrame,
                                 int stateHandle, int nodeIndex) {
        static final ActivePathInfo INVALID = new ActivePathInfo(null, null, StateTreeStateHandle.INVALID, -1);

        public boolean isValid() {
            return frame != null;
        }
    }

    @Nullable
    public Object getOwner() {
        return owner;
    }

    @Nullable
    public StateTree getStateTree() {
        return tree;
    }

    @Nullable
    public StateTreeInstanceData getStorage() {
        return storage;
    }

    private boolean isValidInstanceStorage() {
        return owner != null && tree != null && storage != null;
    }

    /** {@code StateTreeAsyncExecutionContext.h:213-217}. */
    public boolean isValid() {
        return isValidInstanceStorage() && (frameId == 0 || getActivePathInfo().isValid());
    }

    /** {@code StateTreeAsyncExecutionContext.cpp:331-393}. */
    public ActivePathInfo getActivePathInfo() {
        if (!isValidInstanceStorage()) {
            return ActivePathInfo.INVALID;
        }
        StateTreeExecutionState exec = storage.executionState;
        StateTreeExecutionFrame frame = null;
        StateTreeExecutionFrame parent = null;
        for (int i = 0; i < exec.activeFrames.size(); i++) {
            if (exec.activeFrames.get(i).frameId == frameId) {
                frame = exec.activeFrames.get(i);
                parent = i > 0 ? exec.activeFrames.get(i - 1) : null;
                break;
            }
        }
        if (frame == null && temporaryStorage != null) {
            // a frame of the selection it was made in, not running yet: what it hangs from, running or not
            frame = temporaryStorage.temporaryFrame(frameId);
            int parentId = temporaryStorage.parentFrameId(frameId);
            if (frame != null && parentId != 0) {
                parent = activeFrame(exec, parentId);
                if (parent == null) {
                    parent = temporaryStorage.temporaryFrame(parentId);
                }
            }
        }
        if (frame == null) {
            return ActivePathInfo.INVALID;
        }
        if (nodeIndex > frame.activeNodeIndex) {
            return ActivePathInfo.INVALID;
        }
        int stateHandle = StateTreeStateHandle.INVALID;
        if (stateId != 0) {
            stateHandle = frame.activeStates.findHandle(stateId);
            if (!StateTreeStateHandle.isValid(stateHandle) && temporaryStorage != null) {
                stateHandle = temporaryStorage.handleOf(stateId);
            }
            if (!StateTreeStateHandle.isValid(stateHandle)) {
                return ActivePathInfo.INVALID;
            }
        }
        return new ActivePathInfo(frame, parent, stateHandle, nodeIndex);
    }

    @Nullable
    private static StateTreeExecutionFrame activeFrame(StateTreeExecutionState exec, int frameId) {
        for (StateTreeExecutionFrame frame : exec.activeFrames) {
            if (frame.frameId == frameId) {
                return frame;
            }
        }
        return null;
    }

    /** The remembered node's instance data, or null when it is not active — Unreal's {@code GetInstanceDataPtr}. */
    @Nullable
    public Object getInstanceData() {
        ActivePathInfo path = getActivePathInfo();
        if (!path.isValid() || path.nodeIndex() < 0) {
            return null;
        }
        return instanceData(path);
    }

    @SuppressWarnings("unchecked")
    @Nullable
    public <T> T getInstanceData(Class<T> type) {
        Object data = getInstanceData();
        return type.isInstance(data) ? (T) data : null;
    }

    @Nullable
    private Object instanceData(ActivePathInfo path) {
        StateTreeExecutionFrame frame = path.frame();
        StateTree frameTree = frame.tree;
        int index = path.nodeIndex();
        if (frameTree.isGlobalNode(index)) {
            return frame.globalInstances == null ? null : frame.globalInstances[frameTree.globalInstanceIndex(index)];
        }
        if (!StateTreeStateHandle.isValid(path.stateHandle())) {
            return null;
        }
        StateTreeStateInstanceData data = frame.stateData.get(stateId);
        if (data == null) {
            return null;
        }
        int k = index - frameTree.states[data.handle].tasksBegin;
        return k >= 0 && k < data.tasks.length ? data.tasks[k] : null;
    }

    /** The remembered node's execution runtime data — Unreal's {@code GetExecutionRuntimeDataPtr}. */
    @Nullable
    public Object getExecutionRuntimeData() {
        ActivePathInfo path = getActivePathInfo();
        if (!path.isValid() || path.nodeIndex() < 0) {
            return null;
        }
        return storage.executionRuntimeData(path.frame().tree, path.nodeIndex());
    }

    private void checkWrite() {
        if (readOnly) {
            throw new IllegalStateException("a read-only strong execution context cannot change the tree");
        }
    }

    /** {@code StateTreeAsyncExecutionContext.cpp:61-73}. */
    public boolean sendEvent(GameplayTag tag, @Nullable Object payload, String origin) {
        checkWrite();
        if (!isValid()) {
            return false;
        }
        if (!tree.isReadyToRun()) {
            StateTreeLog.DEFAULT.warning("SendEvent: StateTree context is not initialized properly ('" + owner
                    + "' using StateTree '" + tree + "')");
            return true;
        }
        if (storage.eventQueue.sendEvent(owner, tag, payload, origin, StateTreeLog.DEFAULT)) {
            scheduleNextTick(StateTreeScheduledTick.Reason.EVENT);
        }
        return true;
    }

    /** {@code StateTreeAsyncExecutionContext.cpp:76-98}: buffered for the next transitions. */
    public boolean requestTransition(int targetState, TransitionPriority priority, SelectionFallback fallback) {
        checkWrite();
        if (!getActivePathInfo().isValid()) {
            return false;
        }
        storage.addTransitionRequest(new StateTreeInstanceData.TransitionRequest(targetState, priority, fallback, frameId,
                stateId), StateTreeLog.DEFAULT);
        scheduleNextTick(StateTreeScheduledTick.Reason.TRANSITION_REQUEST);
        return true;
    }

    /**
     * {@code StateTreeAsyncExecutionContext.cpp:175-254}: the remembered task's status raised to Succeeded or Failed; when that
     * completes its state (or the global tasks), the next tick handles it. False when the node is not a task of that state
     * or of the global tasks.
     */
    public boolean finishTask(FinishTaskType type) {
        checkWrite();
        ActivePathInfo path = getActivePathInfo();
        if (!path.isValid()) {
            return false;
        }
        StateTreeExecutionFrame frame = path.frame();
        StateTree frameTree = frame.tree;
        int index = path.nodeIndex();
        int status = type == FinishTaskType.SUCCEEDED ? StateTreeRunStatus.SUCCEEDED.toTaskStatus()
                : StateTreeRunStatus.FAILED.toTaskStatus();
        boolean globalTask = index >= frameTree.globalTasksBegin && index < frameTree.globalTasksEnd();
        boolean completed;
        if (frame.globalFrame && globalTask) {
            StateTreeTasksStatus.View global = frame.globalStatus();
            global.setStatusWithPriority(index - frameTree.globalTasksBegin, status);
            completed = global.isCompleted();
        } else if (StateTreeStateHandle.isValid(path.stateHandle())) {
            StateTreeCompactState state = frameTree.states[path.stateHandle()];
            if (index < state.tasksBegin || index >= state.tasksBegin + state.tasksNum) {
                return false;
            }
            StateTreeTasksStatus.View tasks = frame.status(path.stateHandle());
            tasks.setStatusWithPriority(index - state.tasksBegin, status);
            completed = tasks.isCompleted();
        } else {
            return false;
        }
        if (completed) {
            storage.executionState.hasPendingCompletedState = true;
            scheduleNextTick(StateTreeScheduledTick.Reason.COMPLETED_STATE);
        }
        return true;
    }

    /** {@code StateTreeAsyncExecutionContext.cpp:256-273}. */
    public boolean updateScheduledTickRequest(int handle, StateTreeScheduledTick tick) {
        checkWrite();
        if (!isValid()) {
            return false;
        }
        if (storage.executionState.updateScheduledTickRequest(handle, tick)) {
            scheduleNextTick(StateTreeScheduledTick.Reason.SCHEDULED_TICK_REQUEST);
        }
        return true;
    }

    /**
     * {@code StateTreeAsyncExecutionContext.cpp:275-301}: the node's input bindings copied now. True with none; false when the
     * path is not active, or a source cannot be read outside a tick (the owner, external data) — the rest still copied.
     */
    public boolean copyInputBindings() {
        return copyBindings(false);
    }

    /** {@code StateTreeAsyncExecutionContext.cpp:303-329}: the node's output bindings copied out now. */
    public boolean copyOutputBindings() {
        return copyBindings(true);
    }

    private boolean copyBindings(boolean output) {
        checkWrite();
        ActivePathInfo path = getActivePathInfo();
        if (!path.isValid() || path.nodeIndex() < 0) {
            return false;
        }
        StateTreeNodeBase node = path.frame().tree.nodes[path.nodeIndex()];
        int batch = output ? node.outputBindingsBatch : node.bindingsBatch;
        if (batch < 0) {
            return true;
        }
        Object data = instanceData(path);
        if (data == null) {
            return false;
        }
        StateTreePropertyBindings bindings = path.frame().tree.bindings;
        StateTreePropertyBindings.Batch compiled = bindings.batch(batch);
        if (compiled != null && compiled.hasFunctions()) {
            // StateTreeAsyncExecutionContext.cpp:414-419: a property function runs on an execution context, which there is
            // none of here
            return false;
        }
        boolean ok = true;
        for (StateTreePropertyBindings.Copy copy : bindings.batchCopies(batch)) {
            Object source = asyncSource(path, copy.externalHandle);
            if (source == null) {
                ok = false;
                continue;
            }
            ok &= bindings.copyProperty(copy, source, data);
        }
        return ok;
    }

    /** Unreal's {@code DoesRequireInstanceStorage} sources, read from the instance data alone; null for the rest. */
    @Nullable
    private Object asyncSource(ActivePathInfo path, StateTreeDataHandle handle) {
        StateTreeExecutionFrame frame = path.frame();
        switch (handle.source()) {
            case GLOBAL_PARAMETER -> {
                return frame.globalParameters(storage);
            }
            case EVALUATOR, GLOBAL_TASK -> {
                Object[] globals = frame.globalsData();
                return globals == null ? null : globals[frame.tree.globalInstanceIndex(handle.index())];
            }
            case SUBTREE_PARAMETER -> {
                return handle.stateHandle() != frame.rootState ? null : frame.rootParameters(storage);
            }
            case TASK -> {
                int index = frame.activeStates.indexOfReverse(handle.stateHandle());
                if (index < 0) {
                    return null;
                }
                StateTreeStateInstanceData data = frame.stateData.get(frame.activeStates.stateId(index));
                if (data == null) {
                    return null;
                }
                int k = handle.index() - frame.tree.states[data.handle].tasksBegin;
                return k >= 0 && k < data.tasks.length ? data.tasks[k] : null;
            }
            case STATE_PARAMETER -> {
                return frame.parametersOf(handle.stateHandle(), storage);
            }
            default -> {
                return null;
            }
        }
    }

    private void scheduleNextTick(StateTreeScheduledTick.Reason reason) {
        StateTreeExecutionExtension extension = storage.executionState.executionExtension;
        if (tree.isScheduledTickAllowed() && extension != null) {
            extension.scheduleNextTick(reason);
        }
    }
}

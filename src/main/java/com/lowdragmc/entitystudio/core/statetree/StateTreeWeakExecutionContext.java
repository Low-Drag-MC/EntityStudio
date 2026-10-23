package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.FinishTaskType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionFallback;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;

/**
 * <b>A handle a node keeps to reach its tree later</b> — Unreal's {@code FStateTreeWeakExecutionContext}
 * ({@code StateTreeAsyncExecutionContext.h:260-369}, {@code .cpp:499-567}): made inside a node's callback with
 * {@link StateTreeExecutionContext#makeWeakExecutionContext}, it remembers the owner, the tree and the run's instance data
 * weakly, and the frame, state and node being called. Between ticks — from a timer, a network reply, another entity — it
 * can finish the task, send an event or ask for a transition, as long as that frame, state and node are still the active
 * ones. Such a call is only recorded; the next tick acts on it.
 */
public final class StateTreeWeakExecutionContext {

    /** Unreal's default-constructed weak context: never valid. */
    public static final StateTreeWeakExecutionContext EMPTY = new StateTreeWeakExecutionContext();

    final WeakReference<Object> owner;
    final WeakReference<StateTree> tree;
    final WeakReference<StateTreeInstanceData> storage;
    /** 0 when made outside every frame. */
    final int frameId;
    /** 0 for a global node or outside every state. */
    final int stateId;
    /** -1 when made outside every node. */
    final int nodeIndex;
    /**
     * The selection being made or entered when it was made — Unreal's {@code TemporaryStorage}: where its frame is found
     * while that is not running yet (a linked asset's, started before its states are selected).
     */
    final WeakReference<StateTreeExecutionContext.SelectStateResult> temporaryStorage;

    private StateTreeWeakExecutionContext() {
        this.owner = new WeakReference<>(null);
        this.tree = new WeakReference<>(null);
        this.storage = new WeakReference<>(null);
        this.frameId = 0;
        this.stateId = 0;
        this.nodeIndex = -1;
        this.temporaryStorage = new WeakReference<>(null);
    }

    /** {@code StateTreeAsyncExecutionContext.cpp:499-511}. */
    StateTreeWeakExecutionContext(StateTreeExecutionContext context) {
        this.owner = new WeakReference<>(context.getOwner());
        this.tree = new WeakReference<>(context.getStateTree());
        this.storage = new WeakReference<>(context.getInstanceDataStorage());
        StateTreeExecutionFrame frame = context.currentlyProcessedFrame();
        if (frame != null) {
            this.frameId = frame.frameId;
            this.stateId = frame.activeStates.findStateId(context.getCurrentlyProcessedState());
            this.nodeIndex = context.currentlyProcessedNodeIndex();
        } else {
            this.frameId = 0;
            this.stateId = 0;
            this.nodeIndex = -1;
        }
        this.temporaryStorage = new WeakReference<>(context.currentlyProcessedStateSelection());
    }

    @Nullable
    public Object getOwner() {
        return owner.get();
    }

    @Nullable
    public StateTree getStateTree() {
        return tree.get();
    }

    /** Unreal's {@code MakeStrongExecutionContext}: pins what this refers to, with write access. */
    public StateTreeStrongExecutionContext makeStrongExecutionContext() {
        return new StateTreeStrongExecutionContext(this, false);
    }

    /** Unreal's {@code MakeStrongReadOnlyExecutionContext}. */
    public StateTreeStrongExecutionContext makeStrongReadOnlyExecutionContext() {
        return new StateTreeStrongExecutionContext(this, true);
    }

    public boolean sendEvent(GameplayTag tag) {
        return sendEvent(tag, null, "");
    }

    public boolean sendEvent(GameplayTag tag, @Nullable Object payload, String origin) {
        return makeStrongExecutionContext().sendEvent(tag, payload, origin);
    }

    public boolean requestTransition(int targetState) {
        return requestTransition(targetState, TransitionPriority.NORMAL, SelectionFallback.NONE);
    }

    public boolean requestTransition(int targetState, TransitionPriority priority, SelectionFallback fallback) {
        return makeStrongExecutionContext().requestTransition(targetState, priority, fallback);
    }

    public boolean finishTask(FinishTaskType type) {
        return makeStrongExecutionContext().finishTask(type);
    }

    public boolean updateScheduledTickRequest(int handle, StateTreeScheduledTick tick) {
        return makeStrongExecutionContext().updateScheduledTickRequest(handle, tick);
    }
}

package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionFallback;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>Everything one entity's run of a tree keeps</b> — Unreal's {@code FStateTreeInstanceData} / {@code FStateTreeInstanceStorage}
 * ({@code StateTreeInstanceData.h:150-445}): the execution state with its frames and their data, the event queue, buffered
 * transition requests, the global parameters, and the id counter (which Start and Stop never reset).
 */
public final class StateTreeInstanceData {

    /** {@code StateTreeInstanceData.cpp:581-592}: more than this many buffered requests and the next is dropped. */
    public static final int MAX_TRANSITION_REQUESTS = 32;

    StateTreeExecutionState executionState = new StateTreeExecutionState();
    StateTreeEventQueue eventQueue = new StateTreeEventQueue();
    boolean owningEventQueue = true;
    final List<TransitionRequest> transitionRequests = new ArrayList<>();
    @Nullable
    StateTreePropertyBag globalParameters;
    /** Per node of the root tree: Start-to-Stop data. */
    @Nullable
    Object[] runtimeData;
    /**
     * Unreal's {@code TemporaryInstances} for state parameters: made while a state is selected and not active, keyed by
     * frame id and state handle; Enter takes them, and they are dropped after every transition and at the end of Start.
     */
    private final Map<Long, StateTreePropertyBag> temporaryParameters = new HashMap<>();
    private int uniqueIdCounter;

    /** A transition asked for outside the transition pass — Unreal's {@code FStateTreeTransitionRequest}. */
    record TransitionRequest(int targetState, TransitionPriority priority, SelectionFallback fallback, int sourceFrameId,
                             int sourceStateId) {
    }

    public StateTreeExecutionState executionState() {
        return executionState;
    }

    public StateTreeEventQueue eventQueue() {
        return eventQueue;
    }

    @Nullable
    public StateTreePropertyBag globalParameters() {
        return globalParameters;
    }

    public int numTransitionRequests() {
        return transitionRequests.size();
    }

    /** Unreal's {@code GenerateUniqueId} ({@code StateTreeInstanceData.cpp:746-761}): never 0. */
    int generateUniqueId() {
        uniqueIdCounter++;
        if (uniqueIdCounter == 0) {
            uniqueIdCounter++;
        }
        return uniqueIdCounter;
    }

    /** False (and an error) when {@link #MAX_TRANSITION_REQUESTS} are already waiting. */
    boolean addTransitionRequest(TransitionRequest request, StateTreeLog log) {
        if (transitionRequests.size() >= MAX_TRANSITION_REQUESTS) {
            log.error("StateTree: Too many transition requests sent to the state tree; dropping the request.");
            return false;
        }
        transitionRequests.add(request);
        return true;
    }

    /**
     * A node's Start-to-Stop data, made from the tree's defaults the first time it is asked for — Unreal's execution runtime
     * data. ⏳ One tree per run: a linked asset's nodes will need their own.
     */
    @Nullable
    Object executionRuntimeData(StateTree tree, int nodeIndex) {
        if (runtimeData == null) {
            runtimeData = new Object[tree.nodes.length];
        }
        if (nodeIndex < 0 || nodeIndex >= runtimeData.length) {
            return null;
        }
        if (runtimeData[nodeIndex] == null && tree.defaultRuntimeData[nodeIndex] != null) {
            runtimeData[nodeIndex] = StateTreeStructs.copy(tree.defaultRuntimeData[nodeIndex]);
        }
        return runtimeData[nodeIndex];
    }

    private static long temporaryKey(int frameId, int stateHandle) {
        return ((long) frameId << 32) | (stateHandle & 0xFFFFFFFFL);
    }

    @Nullable
    StateTreePropertyBag temporaryParameters(int frameId, int stateHandle) {
        return temporaryParameters.get(temporaryKey(frameId, stateHandle));
    }

    void addTemporaryParameters(int frameId, int stateHandle, StateTreePropertyBag parameters) {
        temporaryParameters.put(temporaryKey(frameId, stateHandle), parameters);
    }

    /** Unreal's {@code ConsumeTemporaryInstanceData}: the temporary parameters, removed; null when none. */
    @Nullable
    StateTreePropertyBag consumeTemporaryParameters(int frameId, int stateHandle) {
        return temporaryParameters.remove(temporaryKey(frameId, stateHandle));
    }

    /** Unreal's {@code ResetTemporaryInstances}. */
    void resetTemporaryInstances() {
        temporaryParameters.clear();
    }

    /** Uses another tree's queue (Unreal's shared event queue); this one stops owning — it never clears it. */
    public void setSharedEventQueue(StateTreeEventQueue queue) {
        eventQueue = queue;
        owningEventQueue = false;
    }

    /**
     * Unreal's {@code Reset} ({@code StateTreeInstanceData.cpp:769-786}): a new execution state, the queue emptied if owned,
     * no requests, no parameters, no runtime data — the id counter kept.
     */
    public void reset() {
        executionState = new StateTreeExecutionState();
        if (owningEventQueue) {
            eventQueue.reset();
        }
        transitionRequests.clear();
        globalParameters = null;
        runtimeData = null;
        temporaryParameters.clear();
    }
}

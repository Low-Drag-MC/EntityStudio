package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionFallback;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Everything one entity's run of a tree keeps</b> — Unreal's {@code FStateTreeInstanceData} /
 * {@code FStateTreeInstanceStorage} ({@code StateTreeInstanceData.h:150-445}): the execution state with its frames and their
 * data, the event queue, buffered transition requests, the global parameters, and the id counter (kept by Start and Stop).
 */
public final class StateTreeInstanceData {

    /** {@code StateTreeInstanceData.cpp:581-592}: at most this many requests wait; the next one is dropped. */
    public static final int MAX_TRANSITION_REQUESTS = 32;

    StateTreeExecutionState executionState = new StateTreeExecutionState();
    StateTreeEventQueue eventQueue = new StateTreeEventQueue();
    boolean owningEventQueue = true;
    final List<TransitionRequest> transitionRequests = new ArrayList<>();

    @Nullable
    StateTreePropertyBag globalParameters;
    /** Per tree the run has had a frame of — the root's and each linked asset's — per node: Start-to-Stop data. */
    private final Map<StateTree, Object[]> runtimeData = new IdentityHashMap<>();
    /**
     * Unreal's {@code TemporaryInstances} for state parameters: made while a state is selected and not active, keyed by
     * frame id and state handle; Enter takes them, and they are dropped after every transition and at the end of Start.
     */
    private final Map<Long, StateTreePropertyBag> temporaryParameters = new HashMap<>();

    private int uniqueIdCounter;
    /** The debugger's recording of the run, null while nobody debugs it — kept by Start and Stop, as the id counter is. */
    @Nullable
    StateTreeTrace trace;

    /** A transition asked for outside the transition pass — Unreal's {@code FStateTreeTransitionRequest}. */
    record TransitionRequest(
            int targetState,
            TransitionPriority priority,
            SelectionFallback fallback,
            int sourceFrameId,
            int sourceStateId) {}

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

    /** What the debugger records of the run, or null — see {@link StateTreeTrace}. */
    @Nullable
    public StateTreeTrace trace() {
        return trace;
    }

    /** Starts recording the run for the debugger, or stops ({@code null}). */
    public void setTrace(@Nullable StateTreeTrace trace) {
        this.trace = trace;
    }

    /**
     * The run's global parameters made a copy of {@code parameters} — Unreal's {@code SetGlobalParameters}
     * ({@code StateTreeInstanceData.cpp:736-744}), with no check: {@link StateTreeExecutionContext#setGlobalParameters} is the
     * one that checks they are the tree's.
     */
    public void setGlobalParameters(StateTreePropertyBag parameters) {
        globalParameters = parameters.copy();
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
     * A node of {@code tree}'s Start-to-Stop data, made from the tree's defaults the first time it is asked for — Unreal's
     * execution runtime data, one block per asset the run has a frame of, kept until Reset ({@code StateTreeInstanceData.cpp
     * :626-650}; Unreal makes a block as the asset's first frame is made — same values).
     */
    @Nullable
    Object executionRuntimeData(StateTree tree, int nodeIndex) {
        Object[] data = runtimeData.computeIfAbsent(tree, t -> new Object[t.nodes.length]);
        if (nodeIndex < 0 || nodeIndex >= data.length) {
            return null;
        }
        if (data[nodeIndex] == null && tree.defaultRuntimeData[nodeIndex] != null) {
            data[nodeIndex] = StateTreeStructs.copy(tree.defaultRuntimeData[nodeIndex]);
        }
        return data[nodeIndex];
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
     * Unreal's {@code Reset} ({@code StateTreeInstanceData.cpp:769-786}): everything but the id counter; a shared event queue
     * is neither emptied nor given up.
     */
    public void reset() {
        executionState = new StateTreeExecutionState();
        if (owningEventQueue) {
            eventQueue.reset();
        }
        transitionRequests.clear();
        globalParameters = null;
        runtimeData.clear();
        temporaryParameters.clear();
    }
}

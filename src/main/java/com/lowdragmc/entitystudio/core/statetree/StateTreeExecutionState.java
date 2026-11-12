package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.UpdatePhase;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where a running tree is</b> — Unreal's {@code FStateTreeExecutionState} ({@code StateTreeExecutionTypes.h:1123-1289}):
 * its active frames (the first the root frame), pending delayed transitions, random stream, scheduled tick requests and
 * statuses. Start and Stop wipe it ({@link StateTreeInstanceData#reset}).
 */
public final class StateTreeExecutionState {

    final List<StateTreeExecutionFrame> activeFrames = new ArrayList<>();
    final List<DelayedTransition> delayedTransitions = new ArrayList<>();
    final StateTreeRandomStream randomStream = new StateTreeRandomStream();
    final List<ScheduledTickRequest> scheduledTickRequests = new ArrayList<>();
    StateTreeScheduledTick cachedScheduledTickRequest = StateTreeScheduledTick.sleep();
    /** Unreal's default is Failed until Start sets it Unset. */
    StateTreeRunStatus lastTickStatus = StateTreeRunStatus.FAILED;

    StateTreeRunStatus treeRunStatus = StateTreeRunStatus.UNSET;
    /** A stop waiting for the phase to end: from Stop, or the tree's end (root global tasks done, root not reselectable). */
    StateTreeRunStatus requestedStop = StateTreeRunStatus.UNSET;

    UpdatePhase currentPhase = UpdatePhase.UNSET;
    int stateChangeCount;
    /** A state or a global frame completed and transitions have not handled it yet. */
    boolean hasPendingCompletedState;

    @Nullable
    StateTreeExecutionExtension executionExtension;

    /** Unreal's {@code FStateTreeTransitionDelayedState} ({@code StateTreeExecutionTypes.h:708-744}). */
    static final class DelayedTransition {
        final int stateId;
        final int transitionIndex;
        float timeLeft;

        @Nullable
        final StateTreeEvent.Shared capturedEvent;
        /** Identity of the captured event, 0 for none — Unreal hashes the pointer. */
        final int capturedEventHash;

        DelayedTransition(
                int stateId,
                int transitionIndex,
                float timeLeft,
                @Nullable StateTreeEvent.Shared capturedEvent,
                int capturedEventHash) {
            this.stateId = stateId;
            this.transitionIndex = transitionIndex;
            this.timeLeft = timeLeft;
            this.capturedEvent = capturedEvent;
            this.capturedEventHash = capturedEventHash;
        }
    }

    /** One scheduled tick request — Unreal's {@code FStateTreeExecutionState::FScheduledTickRequest}. */
    record ScheduledTickRequest(int handle, StateTreeScheduledTick tick) {}

    public List<StateTreeExecutionFrame> activeFrames() {
        return activeFrames;
    }

    /** The active frame {@code frameId}, or null — Unreal's {@code FindActiveFrame}. */
    @Nullable
    StateTreeExecutionFrame findActiveFrame(int frameId) {
        int index = indexOfActiveFrame(frameId);
        return index < 0 ? null : activeFrames.get(index);
    }

    /** Where the active frame {@code frameId} is among them, or -1 — Unreal's {@code IndexOfActiveFrame}. */
    int indexOfActiveFrame(int frameId) {
        for (int i = 0; i < activeFrames.size(); i++) {
            if (activeFrames.get(i).frameId == frameId) {
                return i;
            }
        }
        return -1;
    }

    public StateTreeRunStatus treeRunStatus() {
        return treeRunStatus;
    }

    public StateTreeRunStatus lastTickStatus() {
        return lastTickStatus;
    }

    public int numDelayedTransitions() {
        return delayedTransitions.size();
    }

    public int stateChangeCount() {
        return stateChangeCount;
    }

    /** One active state: its frame, the id it was entered under, its handle — Unreal's {@code FActiveState}. */
    public record ActiveStateRef(int frameId, int stateId, int handle) {}

    /** Every frame's active states, root frame first — Unreal's {@code GetActiveStatePath}. */
    public List<ActiveStateRef> activeStatePath() {
        List<ActiveStateRef> path = new ArrayList<>();
        for (StateTreeExecutionFrame frame : activeFrames) {
            for (int i = 0; i < frame.activeStates.num(); i++) {
                path.add(new ActiveStateRef(frame.frameId, frame.activeStates.stateId(i), frame.activeStates.get(i)));
            }
        }
        return path;
    }

    private static int scheduledHandles;

    /** Unreal's {@code FScheduledTickHandle::GenerateNewHandle}: process-wide, never 0. */
    private static synchronized int newScheduledTickHandle() {
        scheduledHandles++;
        if (scheduledHandles == 0) {
            scheduledHandles++;
        }
        return scheduledHandles;
    }

    /** {@code StateTreeExecutionTypes.cpp:104-110}. */
    int addScheduledTickRequest(StateTreeScheduledTick tick) {
        int handle = newScheduledTickHandle();
        scheduledTickRequests.add(new ScheduledTickRequest(handle, tick));
        recacheScheduledTickRequest();
        return handle;
    }

    /** {@code StateTreeExecutionTypes.cpp:112-122}: true when it changed. */
    boolean updateScheduledTickRequest(int handle, StateTreeScheduledTick tick) {
        for (int i = 0; i < scheduledTickRequests.size(); i++) {
            if (scheduledTickRequests.get(i).handle() == handle) {
                if (!scheduledTickRequests.get(i).tick().equals(tick)) {
                    scheduledTickRequests.set(i, new ScheduledTickRequest(handle, tick));
                    recacheScheduledTickRequest();
                    return true;
                }
                return false;
            }
        }
        return false;
    }

    /** {@code StateTreeExecutionTypes.cpp:124-133}: swap-removed; true when it was there. */
    boolean removeScheduledTickRequest(int handle) {
        for (int i = 0; i < scheduledTickRequests.size(); i++) {
            if (scheduledTickRequests.get(i).handle() == handle) {
                int last = scheduledTickRequests.size() - 1;
                if (i != last) {
                    scheduledTickRequests.set(i, scheduledTickRequests.get(last));
                }
                scheduledTickRequests.remove(last);
                recacheScheduledTickRequest();
                return true;
            }
        }
        return false;
    }

    /** {@code StateTreeExecutionTypes.cpp:135-175}: one as is; else the first every-frame, first next-frame, fastest rate. */
    void recacheScheduledTickRequest() {
        if (scheduledTickRequests.isEmpty()) {
            cachedScheduledTickRequest = StateTreeScheduledTick.sleep();
            return;
        }
        if (scheduledTickRequests.size() == 1) {
            cachedScheduledTickRequest = scheduledTickRequests.get(0).tick();
            return;
        }
        for (ScheduledTickRequest request : scheduledTickRequests) {
            if (request.tick().shouldTickEveryFrames()) {
                cachedScheduledTickRequest = request.tick();
                return;
            }
        }
        for (ScheduledTickRequest request : scheduledTickRequests) {
            if (request.tick().shouldTickOnceNextFrame()) {
                cachedScheduledTickRequest = request.tick();
                return;
            }
        }
        float min = Float.MAX_VALUE;
        for (ScheduledTickRequest request : scheduledTickRequests) {
            min = Math.min(min, request.tick().tickRate());
        }
        cachedScheduledTickRequest =
                StateTreeScheduledTick.customTickRate(min, StateTreeScheduledTick.Reason.SCHEDULED_TICK_REQUEST);
    }
}

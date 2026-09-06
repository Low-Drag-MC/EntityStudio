package com.lowdragmc.entitystudio.core.notify;

import com.lowdragmc.entitystudio.core.montage.MontageInstance;

/**
 * Where a montage's <b>branching points</b> go — synchronously, from inside the sub-stepper, the
 * instant the playhead lands on them ({@code FAnimMontageInstance::BranchingPointEventHandler},
 * {@code AnimMontage.cpp:3019}).
 *
 * <p>The montage does not keep its own list of open branching-point windows any more; it asks
 * {@link #isActive} and tells {@link #begin} / {@link #end}, and the one active-state table in the
 * {@link NotifyDispatcher} holds them beside the queued windows. One table, one instance-id
 * counter, one end-on-terminate path — the previous design had two of each and they disagreed on
 * which half of the interval was open.
 *
 * <p>A window's activity is judged by the montage on {@code (time, endTime]}, Unreal's own
 * convention for branching points ({@code UpdateActiveStateBranchingPoints}), which differs from
 * the {@code [time, endTime)} a clip crosses queued notifies with. Both are Unreal's; the sink does
 * not care, it only opens and closes what it is told.
 */
public interface BranchingPointSink {

    /** An instant branching point, now. */
    void point(MontageInstance instance, NotifyEvent event);

    /** The montage entered a branching-point window; a no-op if that window is already open. */
    void begin(MontageInstance instance, NotifyEvent event);

    /**
     * The montage left a branching-point window, or stopped inside it.
     *
     * @param reachedEnd whether the playhead passed the window's end rather than the montage ending
     */
    void end(MontageInstance instance, NotifyEvent event, boolean reachedEnd);

    boolean isActive(MontageInstance instance, NotifyEvent event);

    /** Ticks every open branching-point window of this play — once per advance. */
    void tick(MontageInstance instance, float deltaSeconds);

    /** Takes everything and does nothing — a player nobody is listening to. */
    BranchingPointSink NONE = new BranchingPointSink() {
        @Override
        public void point(MontageInstance instance, NotifyEvent event) {
        }

        @Override
        public void begin(MontageInstance instance, NotifyEvent event) {
        }

        @Override
        public void end(MontageInstance instance, NotifyEvent event, boolean reachedEnd) {
        }

        @Override
        public boolean isActive(MontageInstance instance, NotifyEvent event) {
            return false;
        }

        @Override
        public void tick(MontageInstance instance, float deltaSeconds) {
        }
    };
}

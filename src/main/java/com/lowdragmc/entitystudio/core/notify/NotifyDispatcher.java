package com.lowdragmc.entitystudio.core.notify;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Turns one update's queue into deliveries, in the order Unreal's
 * {@code UAnimInstance::TriggerAnimNotifies} makes its calls ({@code AnimInstance.cpp:1820-2038}):
 *
 * <ol>
 *   <li>every <b>point</b> in the queue fires, in queue order;</li>
 *   <li>every active <b>state the queue no longer mentions</b> ends;</li>
 *   <li>every state the queue mentions <b>for the first time</b> begins;</li>
 *   <li>every state now active ticks.</li>
 * </ol>
 *
 * <p>End before begin is not an accident of ordering: a state that replaces another on the same
 * frame — a transition from one attack to the next — has to see the old window close before the
 * new one opens, or a handler counting "how many of me are active" reads two.
 *
 * <p><b>The active list holds references, not indices.</b> The queue is cleared every update; what
 * was active last update has to survive that, and it has to survive the clip being edited under it
 * in the editor — Unreal stores a copy for exactly that reason
 * ({@code AnimInstance.h:1518-1525}: "as we need to call NotifyEnd on the event after a deletion in
 * the editor"). A state is matched by {@link NotifyEvent#sameWindow}: the same name on the same
 * lane over the same span — which every player of that clip shares, and which survives the editor
 * rebuilding the clip under a preview.
 *
 * <p><b>Runs on the game thread</b>, after the update it consumes has been joined. It does not know
 * or care what the sink does with a delivery; routing a fire to a handler, an Event Graph or an
 * editor highlight is the sink's business.
 */
public final class NotifyDispatcher {

    /** One state between its begin and its end. */
    private static final class Active {
        NotifyRef ref;
        final int instanceId;
        boolean touched;

        Active(NotifyRef ref, int instanceId) {
            this.ref = ref;
            this.instanceId = instanceId;
        }
    }

    private final List<Active> active = new ArrayList<>();
    /** Fresh per state activation and per point crossing, never reused — Unreal's {@code NotifyInstanceID}. */
    private int nextInstanceId = 1;
    private final List<Active> begun = new ArrayList<>();
    /**
     * Scratch for the states a dispatch ends and ticks. ⚠️ A sink runs author code, and that code
     * may stop the animation — which calls {@link #endAll} on this very dispatcher, from inside the
     * loop that was walking {@link #active}. So every loop below walks a copy and never the live
     * list, and what is being ended is taken off the live list <i>before</i> its sink runs, so an
     * {@code endAll} from inside ends only what is still active and nothing ends twice.
     */
    private final List<Active> scratch = new ArrayList<>();

    /**
     * Delivers one update's crossings and clears the queue.
     *
     * @param queue        what the update queued
     * @param deltaSeconds how much source time the update covered — what a state's tick reports
     * @param sink         where every delivery goes, in order
     */
    public void dispatch(NotifyQueue queue, float deltaSeconds, Consumer<NotifyFire> sink) {
        for (int i = 0; i < active.size(); i++) {
            active.get(i).touched = false;
        }
        begun.clear();
        List<NotifyRef> refs = queue.refs();
        // 1. points, and the state bookkeeping, in queue order
        for (int i = 0; i < refs.size(); i++) {
            NotifyRef ref = refs.get(i);
            if (!ref.event().isState()) {
                sink.accept(new NotifyFire(ref, NotifyPhase.POINT, 0f, 0f, false, nextInstanceId++));
                continue;
            }
            Active found = find(ref);
            if (found != null) {
                found.ref = ref;   // the newer reference: where the playhead is now, and whether it reached the end
                found.touched = true;
            } else {
                Active made = new Active(ref, nextInstanceId++);
                made.touched = true;
                active.add(made);
                begun.add(made);
            }
        }
        queue.reset();
        // 2. end what vanished — taken off the live list first, then told (see scratch)
        scratch.clear();
        for (int i = active.size() - 1; i >= 0; i--) {
            if (!active.get(i).touched) {
                scratch.add(active.remove(i));
            }
        }
        for (int i = scratch.size() - 1; i >= 0; i--) {
            Active state = scratch.get(i);
            sink.accept(new NotifyFire(state.ref, NotifyPhase.END, 0f, 0f, state.ref.reachedEnd(),
                    state.instanceId));
        }
        // 3. begin what is new
        for (int i = 0; i < begun.size(); i++) {
            Active state = begun.get(i);
            sink.accept(new NotifyFire(state.ref, NotifyPhase.BEGIN, state.ref.event().duration(), 0f,
                    false, state.instanceId));
        }
        begun.clear();
        // 4. tick everything active — as of now: a sink above may have ended some of it
        scratch.clear();
        scratch.addAll(active);
        for (int i = 0; i < scratch.size(); i++) {
            Active state = scratch.get(i);
            if (active.contains(state)) {
                sink.accept(new NotifyFire(state.ref, NotifyPhase.TICK, 0f, deltaSeconds, false,
                        state.instanceId));
            }
        }
        scratch.clear();
    }

    /**
     * Ends the active states whose ref {@code which} accepts, leaving the rest running.
     *
     * <p>What this is for: a montage can be advanced by either of two clocks, and each dispatches
     * through a different dispatcher. When the owning clock changes — a player presses F5, an
     * entity walks off the screen — the states the abandoned dispatcher is holding will never be
     * mentioned again, so they would never end, while the new one opens them a second time. The
     * clip notifies in the same dispatcher are not affected and must keep running, which is why
     * this is not {@link #endAll}.
     */
    public void endWhere(Predicate<NotifyRef> which, Consumer<NotifyFire> sink) {
        if (active.isEmpty()) {
            return;
        }
        List<Active> ending = new ArrayList<>();
        for (int i = active.size() - 1; i >= 0; i--) {
            if (which.test(active.get(i).ref)) {
                ending.add(active.remove(i));
            }
        }
        for (Active state : ending) {
            sink.accept(new NotifyFire(state.ref, NotifyPhase.END, 0f, 0f, false, state.instanceId));
        }
    }

    /**
     * Ends every active state now, as cut short — the animation stopped, the instance is going
     * away, the preview was reset. Unreal's {@code EndNotifyStates} ({@code AnimInstance.cpp:2130}).
     */
    public void endAll(Consumer<NotifyFire> sink) {
        if (active.isEmpty()) {
            return;
        }
        // off the live list before any sink runs, so a sink that calls back in finds nothing left
        List<Active> ending = new ArrayList<>(active);
        active.clear();
        for (int i = ending.size() - 1; i >= 0; i--) {
            Active state = ending.get(i);
            sink.accept(new NotifyFire(state.ref, NotifyPhase.END, 0f, 0f, false, state.instanceId));
        }
    }

    /** How many states are between their begin and their end. */
    public int activeCount() {
        return active.size();
    }

    /** Whether this state is between its begin and its end. */
    public boolean isActive(NotifyEvent event) {
        return find(event) != null;
    }

    /** The active state a queued ref continues: the same window from the same montage play. */
    @Nullable
    private Active find(NotifyRef ref) {
        for (int i = 0; i < active.size(); i++) {
            Active state = active.get(i);
            if (state.ref.sameWindow(ref)) {
                return state;
            }
        }
        return null;
    }

    @Nullable
    private Active find(NotifyEvent event) {
        for (int i = 0; i < active.size(); i++) {
            Active state = active.get(i);
            if (state.ref.event().sameWindow(event)) {
                return state;
            }
        }
        return null;
    }
}

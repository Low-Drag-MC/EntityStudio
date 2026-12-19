package com.lowdragmc.entitystudio.core.notify;

import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Turns crossings into calls on the notifies, and keeps the one table of open windows.
 *
 * <p>The queued path ({@link #dispatch}) delivers one update's {@link NotifyQueue} in the order
 * Unreal's {@code UAnimInstance::TriggerAnimNotifies} makes its calls:
 *
 * <ol>
 *   <li>every instant in the queue fires, in queue order;</li>
 *   <li>every open window the queue no longer mentions ends;</li>
 *   <li>every window the queue mentions for the first time begins;</li>
 *   <li>every open window ticks.</li>
 * </ol>
 *
 * End before begin is not an accident of ordering: a window that replaces another on the same
 * frame — a transition from one attack to the next — has to see the old one close before the new
 * one opens, or a notify counting "how many of me are open" reads two.
 *
 * <p>The synchronous path is {@link BranchingPointSink}: a montage's branching points arrive from
 * inside its sub-stepper, the instant the playhead lands on them, and open and close their windows
 * in the same table. They are told apart only so that step 2 above does not end them for not being
 * in a queue they were never in.
 *
 * <p>The table holds references, not indices. The queue is cleared every update; what was open last
 * update has to survive that, and it has to survive the clip being edited under it in the editor —
 * Unreal stores a copy for that reason ({@code UAnimInstance::ActiveAnimNotifyState}). A window is
 * matched by {@link NotifyRef#sameWindow}: the same event id of the same asset from the same montage
 * play.
 *
 * <p>Runs on the game thread, after the update it consumes has been joined. It calls the
 * notify itself — {@link InstantNotify#notify}, {@link StateNotify}'s three — and then tells every
 * {@link #addListener listener}; the editor's highlight and the tests are listeners. A notify that
 * throws is logged once per type per dispatcher and the exception swallowed, then and every time
 * after: the alternative is a stack trace per crossing per entity, or a frame that dies because a
 * footstep did. It keeps firing, because a state whose begin threw still has to see its end.
 */
public final class NotifyDispatcher implements BranchingPointSink {

    private static final Logger LOGGER = LoggerFactory.getLogger(NotifyDispatcher.class);

    /** One window between its begin and its end. */
    private static final class Active {
        NotifyRef ref;
        final int instanceId;
        /** Opened by a branching point: closed by the montage, never by a queue that omits it. */
        final boolean branching;

        boolean touched;
        /** What {@link StateNotify#begin} returned. */
        @Nullable
        Object state;

        Active(NotifyRef ref, int instanceId, boolean branching) {
            this.ref = ref;
            this.instanceId = instanceId;
            this.branching = branching;
        }
    }

    private NotifyEnvironment env;
    private Object host = NO_HOST;

    @Nullable
    private NamedNotifyTarget namedTarget;

    @Nullable
    private MontagePlayer montages;

    private final List<Consumer<NotifyFire>> listeners = new ArrayList<>();
    private final Set<NotifyType<?>> warned = new HashSet<>();

    private final List<Active> active = new ArrayList<>();
    /** Fresh per window and per instant crossing, never reused — Unreal's {@code NotifyInstanceID}. */
    private int nextInstanceId = 1;

    private final List<Active> begun = new ArrayList<>();
    /**
     * Scratch for the windows a dispatch ends and ticks. A notify runs author code, and that
     * code may stop the animation — which calls {@link #endAll} on this very dispatcher, from inside
     * the loop that was walking {@link #active}. So every loop below walks a copy and never the live
     * list, and what is being ended is taken off the live list before its notify runs, so an
     * {@code endAll} from inside ends only what is still open and nothing ends twice.
     */
    private final List<Active> scratch = new ArrayList<>();

    /** Stands in for a host until one is bound — a test driving a dispatcher by hand. */
    private static final Object NO_HOST = new Object();

    public NotifyDispatcher(NotifyEnvironment env) {
        this.env = env;
    }

    public NotifyDispatcher() {
        this(new NotifyEnvironment());
    }

    public NotifyEnvironment env() {
        return env;
    }

    /**
     * Delivers into {@code env} from now on, another dispatcher's: a linked layer's delivers where its main instance's
     * does, so what is true of that place (a client, the bones, a preview's services) is set there once.
     */
    public void shareEnvironment(NotifyEnvironment env) {
        this.env = Objects.requireNonNull(env);
    }

    /** What the animation is playing on — see {@link NotifyContext#host()}. */
    public void setHost(@Nullable Object host) {
        this.host = host == null ? NO_HOST : host;
    }

    public void setNamedTarget(@Nullable NamedNotifyTarget target) {
        this.namedTarget = target;
    }

    public void setMontages(@Nullable MontagePlayer montages) {
        this.montages = montages;
    }

    /** Observes every delivery, after the notify has had it. */
    public void addListener(Consumer<NotifyFire> listener) {
        listeners.add(listener);
    }

    public void removeListener(Consumer<NotifyFire> listener) {
        listeners.remove(listener);
    }

    // ---- the queued path -----------------------------------------------------------------------

    /**
     * Delivers one update's crossings and clears the queue.
     *
     * @param queue        what the update queued
     * @param deltaSeconds how much source time the update covered — what a state's tick reports
     */
    public void dispatch(NotifyQueue queue, float deltaSeconds) {
        for (int i = 0; i < active.size(); i++) {
            active.get(i).touched = false;
        }
        begun.clear();
        List<NotifyRef> refs = queue.refs();
        // 1. instants, and the window bookkeeping, in queue order
        for (int i = 0; i < refs.size(); i++) {
            NotifyRef ref = refs.get(i);
            if (!ref.event().isState()) {
                deliver(new NotifyFire(ref, NotifyPhase.POINT, 0f, 0f, false, nextInstanceId++), null);
                continue;
            }
            Active found = find(ref);
            if (found != null) {
                found.ref = ref; // the newer reference: where the playhead is now, and whether it reached the end
                found.touched = true;
            } else {
                Active made = new Active(ref, nextInstanceId++, false);
                made.touched = true;
                active.add(made);
                begun.add(made);
            }
        }
        queue.reset();
        // 2. end what vanished — taken off the live list first, then told (see scratch)
        scratch.clear();
        for (int i = active.size() - 1; i >= 0; i--) {
            Active window = active.get(i);
            if (!window.branching && !window.touched) {
                scratch.add(active.remove(i));
            }
        }
        for (int i = scratch.size() - 1; i >= 0; i--) {
            Active window = scratch.get(i);
            deliver(
                    new NotifyFire(window.ref, NotifyPhase.END, 0f, 0f, window.ref.reachedEnd(), window.instanceId),
                    window);
        }
        // 3. begin what is new
        for (int i = 0; i < begun.size(); i++) {
            Active window = begun.get(i);
            deliver(
                    new NotifyFire(
                            window.ref, NotifyPhase.BEGIN, window.ref.event().duration(), 0f, false, window.instanceId),
                    window);
        }
        begun.clear();
        // 4. tick everything open — as of now: a notify above may have ended some of it. Branching
        // windows tick from the montage's advance, which knows the montage's own step.
        scratch.clear();
        scratch.addAll(active);
        for (int i = 0; i < scratch.size(); i++) {
            Active window = scratch.get(i);
            if (!window.branching && active.contains(window)) {
                deliver(
                        new NotifyFire(window.ref, NotifyPhase.TICK, 0f, deltaSeconds, false, window.instanceId),
                        window);
            }
        }
        scratch.clear();
    }

    // ---- the synchronous path: BranchingPointSink ----------------------------------------------

    private static NotifyRef refOf(MontageInstance instance, NotifyEvent event, boolean reachedEnd) {
        return new NotifyRef(
                event,
                instance.montage(),
                instance.montage().name(),
                instance.notifyWeight(),
                instance.position(),
                reachedEnd,
                instance.instanceId());
    }

    @Override
    public void point(MontageInstance instance, NotifyEvent event) {
        deliver(
                new NotifyFire(refOf(instance, event, false), NotifyPhase.POINT, 0f, 0f, false, nextInstanceId++),
                null);
    }

    @Override
    public void begin(MontageInstance instance, NotifyEvent event) {
        if (isActive(instance, event)) {
            return;
        }
        // No `touched` here: a branching window is closed by the montage that opened it and never
        // by a queue that omits it, so dispatch() checks `branching` before it looks at `touched`
        // and never reads this one's.
        Active made = new Active(refOf(instance, event, false), nextInstanceId++, true);
        active.add(made);
        deliver(new NotifyFire(made.ref, NotifyPhase.BEGIN, event.duration(), 0f, false, made.instanceId), made);
    }

    @Override
    public void end(MontageInstance instance, NotifyEvent event, boolean reachedEnd) {
        Active window = find(instance.instanceId(), instance.montage().name(), event);
        if (window == null) {
            return;
        }
        active.remove(window);
        window.ref = refOf(instance, event, reachedEnd);
        deliver(new NotifyFire(window.ref, NotifyPhase.END, 0f, 0f, reachedEnd, window.instanceId), window);
    }

    @Override
    public boolean isActive(MontageInstance instance, NotifyEvent event) {
        return find(instance.instanceId(), instance.montage().name(), event) != null;
    }

    @Override
    public void tick(MontageInstance instance, float deltaSeconds) {
        if (active.isEmpty()) {
            return;
        }
        List<Active> ticking = new ArrayList<>();
        for (int i = 0; i < active.size(); i++) {
            Active window = active.get(i);
            if (window.branching && window.ref.montageInstanceId() == instance.instanceId()) {
                ticking.add(window);
            }
        }
        for (Active window : ticking) {
            if (active.contains(window)) {
                deliver(
                        new NotifyFire(window.ref, NotifyPhase.TICK, 0f, deltaSeconds, false, window.instanceId),
                        window);
            }
        }
    }

    // ---- ending early --------------------------------------------------------------------------

    /**
     * Ends the open windows whose ref {@code which} accepts, leaving the rest open.
     *
     * <p>What this is for: a montage can be advanced by either of two clocks, and each dispatches
     * through a different dispatcher. When the owning clock changes — a player presses F5, an
     * entity walks off the screen — the windows the abandoned dispatcher is holding will never be
     * mentioned again, so they would never end, while the new one opens them a second time. The
     * clip notifies in the same dispatcher are not affected and must keep running, which is why
     * this is not {@link #endAll}.
     */
    public void endWhere(Predicate<NotifyRef> which) {
        if (active.isEmpty()) {
            return;
        }
        List<Active> ending = new ArrayList<>();
        for (int i = active.size() - 1; i >= 0; i--) {
            if (which.test(active.get(i).ref)) {
                ending.add(active.remove(i));
            }
        }
        for (Active window : ending) {
            deliver(new NotifyFire(window.ref, NotifyPhase.END, 0f, 0f, false, window.instanceId), window);
        }
    }

    /**
     * Gives the open windows {@code which} accepts to {@code to}, as they are — no END here, no
     * BEGIN there: the window, what its begin returned and its instance id move across, so {@code to}
     * finds it already open when it next hears of it and ends it once, when it really ends.
     *
     * <p>What this is for is {@link #endWhere}'s case done without the blink. When a montage changes
     * which clock advances it, ending its windows on one dispatcher for the other to open again is a
     * window that closes and reopens on a frame nothing happened on — a tag a window holds is dropped
     * and taken again, and whatever waits for it to go sees it go. Unreal has one table of open
     * states per anim instance ({@code ActiveAnimNotifyState}) whichever way the montage is ticked,
     * so nothing there ever ends early for being ticked differently.
     */
    public void handOver(Predicate<NotifyRef> which, NotifyDispatcher to) {
        if (active.isEmpty() || to == this) {
            return;
        }
        for (int i = 0; i < active.size(); i++) {
            Active window = active.get(i);
            if (!which.test(window.ref)) {
                continue;
            }
            active.remove(i--);
            window.touched = false;
            to.active.add(window);
            // its id travels with it, so the other side must not hand the same one out again
            to.nextInstanceId = Math.max(to.nextInstanceId, window.instanceId + 1);
        }
    }

    /**
     * Makes this the dispatcher a montage player's windows live in: the ones {@code from} holds for its
     * plays come across as they are ({@link #handOver}), and the player's branching points are sent
     * here from now on.
     *
     * <p>The two move together or not at all. A branching window is opened and closed by the
     * player calling its sink; moved without re-pointing the sink, the player asks the old dispatcher
     * whether the window is open, is told no, and begins it a second time there — while the copy that
     * moved is never ended, and a {@code Montage In Window} counting it answers yes for good.
     */
    public void adoptMontageWindows(NotifyDispatcher from, MontagePlayer player) {
        from.handOver(ref -> ref.montageInstanceId() != 0, this);
        player.setNotifySink(this);
    }

    /**
     * Ends every open window now, as cut short — the animation stopped, the instance is going
     * away, the preview was reset. Unreal's {@code EndNotifyStates}.
     */
    public void endAll() {
        if (active.isEmpty()) {
            return;
        }
        // off the live list before any notify runs, so one that calls back in finds nothing left
        List<Active> ending = new ArrayList<>(active);
        active.clear();
        for (int i = ending.size() - 1; i >= 0; i--) {
            Active window = ending.get(i);
            deliver(new NotifyFire(window.ref, NotifyPhase.END, 0f, 0f, false, window.instanceId), window);
        }
    }

    /** How many windows are between their begin and their end. */
    public int activeCount() {
        return active.size();
    }

    /** Whether any player's window on this event is open. */
    public boolean isActive(NotifyEvent event) {
        for (int i = 0; i < active.size(); i++) {
            if (active.get(i).ref.event().id() == event.id()) {
                return true;
            }
        }
        return false;
    }

    // ---- delivery ------------------------------------------------------------------------------

    /**
     * One delivery: the notify's own method for the phase, then the listeners.
     *
     * @param open the window this belongs to, so a state's {@code begin} value can be kept for its
     *             {@code end}; null for an instant, which has nothing to keep
     */
    private void deliver(NotifyFire fire, @Nullable Active open) {
        NotifyEvent event = fire.event();
        Notify notify = event.instance();
        boolean wanted = !notify.type().isUnknown() && (!env.editorPreview() || event.fireInEditor());
        if (wanted) {
            NotifyContext ctx = new NotifyContext(fire, host, namedTarget, montages, env);
            try {
                call(notify, fire.phase(), ctx, open);
            } catch (RuntimeException e) {
                if (warned.add(notify.type())) {
                    LOGGER.warn(
                            "Notify {} threw on '{}' ({}); further failures of this type are not logged",
                            notify.type(),
                            fire.name(),
                            fire.phase(),
                            e);
                }
            }
        }
        for (int i = 0; i < listeners.size(); i++) {
            listeners.get(i).accept(fire);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void call(Notify notify, NotifyPhase phase, NotifyContext ctx, @Nullable Active open) {
        if (notify instanceof InstantNotify instant) {
            if (phase == NotifyPhase.POINT) {
                instant.notify(ctx);
            }
            return;
        }
        if (notify instanceof StateNotify state) {
            switch (phase) {
                case BEGIN -> {
                    Object made = state.begin(ctx);
                    if (open != null) {
                        open.state = made;
                    }
                }
                case TICK -> state.tick(ctx, open == null ? null : open.state);
                case END -> {
                    Object held = open == null ? null : open.state;
                    if (open != null) {
                        open.state = null;
                    }
                    state.end(ctx, held);
                }
                default -> {}
            }
        }
    }

    @Nullable
    private Active find(NotifyRef ref) {
        for (int i = 0; i < active.size(); i++) {
            Active window = active.get(i);
            if (window.ref.sameWindow(ref)) {
                return window;
            }
        }
        return null;
    }

    @Nullable
    private Active find(int montageInstanceId, String sourceName, NotifyEvent event) {
        for (int i = 0; i < active.size(); i++) {
            Active window = active.get(i);
            if (window.ref.sameWindow(montageInstanceId, sourceName, event)) {
                return window;
            }
        }
        return null;
    }
}

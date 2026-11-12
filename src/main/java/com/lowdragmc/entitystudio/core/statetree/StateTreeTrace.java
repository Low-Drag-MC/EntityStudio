package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent.Frame;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent.Kind;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent.Property;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent.SourceType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent.Verbosity;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.UpdatePhase;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What one run of a tree did, recorded for the debugger</b> — Unreal's StateTree trace channel ({@code StateTreeTrace.cpp},
 * research {@code ue-debugger.md} §1), for one instance: the execution context writes an event where Unreal's
 * {@code UE_STATETREE_DEBUG_*} macros do, and the debugger reads them back.
 *
 * <p>⚠️ <b>Only while somebody debugs the run</b>: {@link StateTreeInstanceData#trace()} is null otherwise, and every call site
 * asks first, as Unreal's macros test the channel — so a tree nobody watches pays one null check per site and writes nothing.
 *
 * <p><b>Phases are written lazily</b>, as Unreal's are ({@code StateTreeTrace.cpp:446-582}): a phase that is opened is only
 * written when something happens inside it, and its close only if its open was — so a tick in which nothing happened is not a
 * column of empty folders. Everything else is written as it happens.
 *
 * <p>Kept for {@value #RETAIN_TICKS} ticks, {@value #MAX_EVENTS} events at most: a reading takes the last few ticks, and the
 * debugger keeps the history on its side.
 */
public final class StateTreeTrace {

    /** Long enough for a reading to find what happened since the one before, whatever the jitter. */
    public static final int RETAIN_TICKS = 60;
    /** A tree that writes more than this in three seconds is pathological, and the oldest go. */
    public static final int MAX_EVENTS = 20_000;

    /**
     * A breakpoint on an element of a tree — Unreal's {@code FStateTreeDebuggerBreakpoint} ({@code StateTreeDebuggerTypes.h
     * :17-24}): a state or a task entered or exited, a transition applied; the element by its editor id.
     */
    public record Breakpoint(Type type, UUID element) {
        /** Unreal's {@code EStateTreeBreakpointType}. */
        public enum Type {
            ON_ENTER,
            ON_EXIT,
            ON_TRANSITION
        }
    }

    private final LongSupplier clock;
    private final ArrayDeque<StateTreeTraceEvent> events = new ArrayDeque<>();
    private final long since;
    private long nextSeq = 1;
    private int execution;
    /** The open phases, outermost first — each written or not yet ({@link #flushPhases}). */
    private final List<OpenPhase> phases = new ArrayList<>();
    /** What the node being run said of itself for its next event — Unreal's {@code SET_NODE_CUSTOM_TRACE_TEXT}. */
    @Nullable
    private String customText;

    private boolean customOverride;
    private List<Breakpoint> breakpoints = List.of();

    @Nullable
    private StateTreeTraceEvent hit;

    @Nullable
    private Consumer<StateTreeTraceEvent> onBreakpoint;

    private static final class OpenPhase {
        final UpdatePhase phase;

        @Nullable
        final StateTree tree;

        final int state;
        boolean written;

        OpenPhase(UpdatePhase phase, @Nullable StateTree tree, int state) {
            this.phase = phase;
            this.tree = tree;
            this.state = state;
        }
    }

    /**
     * @param clock     the game tick now — what every event is stamped with
     * @param execution the run the recording begins in: the one running, or 0 when none is
     */
    public StateTreeTrace(LongSupplier clock, int execution) {
        this.clock = clock;
        this.execution = execution;
        this.since = clock.getAsLong();
    }

    /** The tick the recording began in: nothing before it was recorded. */
    public long since() {
        return since;
    }

    /** The run being recorded, counting from 1 — 0 before the first. */
    public int execution() {
        return execution;
    }

    /** The number of the last event recorded, 0 before the first. */
    public long lastSeq() {
        return nextSeq - 1;
    }

    // ------------------------------------------------------------------------------------------------- recording

    /** The run starting ({@code PUSH}, a new execution) or stopping ({@code POP}) — Unreal's instance event (EC:1557, 1743). */
    void instance(StateTreeTraceEventType type, StateTree tree) {
        if (type == StateTreeTraceEventType.PUSH) {
            execution++;
        }
        add(
                Kind.INSTANCE,
                type,
                tree,
                StateTreeStateHandle.INVALID,
                StateTreeStateHandle.INVALID,
                StateTreeRunStatus.UNSET,
                TransitionPriority.NONE,
                SourceType.UNSET,
                Verbosity.LOG,
                null,
                null,
                null);
    }

    /** A phase opened — Unreal's {@code UE_STATETREE_DEBUG_ENTER_PHASE}, for {@code state} or none. */
    void phasePush(UpdatePhase phase, @Nullable StateTree tree, int state) {
        phases.add(new OpenPhase(phase, tree, state));
    }

    /** The innermost phase closed — Unreal's {@code UE_STATETREE_DEBUG_EXIT_PHASE}; written only if its open was. */
    void phasePop(UpdatePhase phase) {
        if (phases.isEmpty()) {
            return;
        }
        OpenPhase open = phases.removeLast();
        if (open.phase != phase) {
            // a phase left by an exception: its close is the outer one's, not to be written in its name
            phases.clear();
            return;
        }
        if (open.written) {
            write(
                    Kind.PHASE,
                    StateTreeTraceEventType.POP,
                    open.phase,
                    open.tree,
                    open.state,
                    StateTreeStateHandle.INVALID,
                    StateTreeRunStatus.UNSET,
                    TransitionPriority.NONE,
                    SourceType.UNSET,
                    Verbosity.LOG,
                    null,
                    null,
                    null);
        }
    }

    /** A node threw out of a phase: every open scope is given up, as the run's phase is. */
    void abandonPhases() {
        phases.clear();
        customText = null;
        customOverride = false;
    }

    /** A state event — Unreal's {@code UE_STATETREE_DEBUG_STATE_EVENT} and its scoped Push / Pop. */
    void state(StateTreeTraceEventType type, StateTree tree, int state) {
        add(
                Kind.STATE,
                type,
                tree,
                state,
                StateTreeStateHandle.INVALID,
                StateTreeRunStatus.UNSET,
                TransitionPriority.NONE,
                SourceType.UNSET,
                Verbosity.LOG,
                null,
                null,
                null);
    }

    /** A task returned — Unreal's {@code UE_STATETREE_DEBUG_TASK_EVENT}: its data after the call and its status. */
    void task(
            StateTreeTraceEventType type, StateTree tree, int node, @Nullable Object data, StateTreeRunStatus status) {
        node(Kind.TASK, type, tree, node, data, status);
    }

    /** An evaluator ran — Unreal's {@code UE_STATETREE_DEBUG_EVALUATOR_EVENT}. */
    void evaluator(StateTreeTraceEventType type, StateTree tree, int node, @Nullable Object data) {
        node(Kind.EVALUATOR, type, tree, node, data, StateTreeRunStatus.UNSET);
    }

    /** A condition was tested, or forced — Unreal's {@code UE_STATETREE_DEBUG_CONDITION_EVENT}; no data for a forced one. */
    void condition(StateTreeTraceEventType type, StateTree tree, int node, @Nullable Object data) {
        node(Kind.CONDITION, type, tree, node, data, StateTreeRunStatus.UNSET);
    }

    private void node(
            Kind kind,
            StateTreeTraceEventType type,
            StateTree tree,
            int node,
            @Nullable Object data,
            StateTreeRunStatus status) {
        String text = customText;
        boolean override = customOverride;
        customText = null;
        customOverride = false;
        // Unreal's Override: the node's own words instead of its data (StateTreeTrace.cpp:604-607)
        List<Property> rows = override ? null : StateTreeTraceText.export(data);
        add(
                kind,
                type,
                tree,
                node,
                StateTreeStateHandle.INVALID,
                status,
                TransitionPriority.NONE,
                SourceType.UNSET,
                Verbosity.LOG,
                text,
                rows,
                null);
    }

    /**
     * A transition evaluated, requested or applied — Unreal's {@code UE_STATETREE_DEBUG_TRANSITION_EVENT} with its
     * {@code FStateTreeTransitionSource}: {@code transition} is the compiled index in {@code tree}, -1 for one no asset holds.
     */
    void transition(
            StateTreeTraceEventType type,
            SourceType source,
            StateTree tree,
            int transition,
            int target,
            TransitionPriority priority) {
        add(
                Kind.TRANSITION,
                type,
                tree,
                transition,
                target,
                StateTreeRunStatus.UNSET,
                priority,
                source,
                Verbosity.LOG,
                null,
                null,
                null);
    }

    /**
     * A line of Unreal's {@code UE_STATETREE_DEBUG_LOG_EVENT} — and what the run's log says besides, which Unreal sends to
     * its Visual Logger: there is none here, and a warning the debugger did not show would be one nobody saw.
     */
    public void log(Verbosity verbosity, String message) {
        add(
                Kind.LOG,
                StateTreeTraceEventType.UNSET,
                null,
                StateTreeStateHandle.INVALID,
                StateTreeStateHandle.INVALID,
                StateTreeRunStatus.UNSET,
                TransitionPriority.NONE,
                SourceType.UNSET,
                verbosity,
                message,
                null,
                null);
    }

    /** The active states now, every frame's — Unreal's {@code UE_STATETREE_DEBUG_ACTIVE_STATES_EVENT}. */
    public void activeStates(List<StateTreeExecutionFrame> frames) {
        List<Frame> active = new ArrayList<>(frames.size());
        for (StateTreeExecutionFrame frame : frames) {
            int[] states = new int[frame.activeStates.num()];
            for (int i = 0; i < states.length; i++) {
                states[i] = frame.activeStates.get(i);
            }
            active.add(new Frame(frame.tree, states));
        }
        add(
                Kind.ACTIVE_STATES,
                StateTreeTraceEventType.UNSET,
                null,
                StateTreeStateHandle.INVALID,
                StateTreeStateHandle.INVALID,
                StateTreeRunStatus.UNSET,
                TransitionPriority.NONE,
                SourceType.UNSET,
                Verbosity.LOG,
                null,
                null,
                List.copyOf(active));
    }

    /**
     * What the node being run says of itself on its next event — Unreal's {@code SET_NODE_CUSTOM_TRACE_TEXT}
     * ({@code StateTreeNodeBase.h:14-24}): {@code override} instead of its data, else beside it.
     */
    void setCustomText(String text, boolean override) {
        customText = customText == null || override ? text : customText + text;
        customOverride = override;
    }

    /** Something that happened — not a phase's own open or close, which {@link #flushPhases} and {@link #phasePop} write. */
    private void add(
            Kind kind,
            StateTreeTraceEventType type,
            @Nullable StateTree tree,
            int index,
            int target,
            StateTreeRunStatus status,
            TransitionPriority priority,
            SourceType source,
            Verbosity verbosity,
            @Nullable String text,
            @Nullable List<Property> data,
            @Nullable List<Frame> frames) {
        flushPhases();
        StateTreeTraceEvent event = write(
                kind,
                type,
                UpdatePhase.UNSET,
                tree,
                index,
                target,
                status,
                priority,
                source,
                verbosity,
                text,
                data,
                frames);
        checkBreakpoints(event);
    }

    /** The phases opened and not yet written, written — something happened in them. */
    private void flushPhases() {
        for (OpenPhase open : phases) {
            if (!open.written) {
                open.written = true;
                write(
                        Kind.PHASE,
                        StateTreeTraceEventType.PUSH,
                        open.phase,
                        open.tree,
                        open.state,
                        StateTreeStateHandle.INVALID,
                        StateTreeRunStatus.UNSET,
                        TransitionPriority.NONE,
                        SourceType.UNSET,
                        Verbosity.LOG,
                        null,
                        null,
                        null);
            }
        }
    }

    private StateTreeTraceEvent write(
            Kind kind,
            StateTreeTraceEventType type,
            UpdatePhase phase,
            @Nullable StateTree tree,
            int index,
            int target,
            StateTreeRunStatus status,
            TransitionPriority priority,
            SourceType source,
            Verbosity verbosity,
            @Nullable String text,
            @Nullable List<Property> data,
            @Nullable List<Frame> frames) {
        long tick = clock.getAsLong();
        StateTreeTraceEvent event = new StateTreeTraceEvent(
                nextSeq++, tick, execution, kind, type, phase, tree, index, target, status, priority, source, verbosity,
                text, data, frames);
        events.addLast(event);
        while (events.size() > MAX_EVENTS
                || (events.size() > 1 && events.peekFirst().tick() < tick - RETAIN_TICKS)) {
            events.removeFirst();
        }
        return event;
    }

    // ------------------------------------------------------------------------------------------------- breakpoints

    /** As many breakpoints as a person sets in a tree, and then some: one more is not taken. */
    public static final int MAX_BREAKPOINTS = 256;

    /**
     * One breakpoint set or taken off — the debugger's toggle. ⚠️ One at a time, not the debugger's whole set: two debuggers
     * looking at the same run share its breakpoints, and each sending the set it has would take the other's off.
     */
    public void setBreakpoint(Breakpoint breakpoint, boolean on) {
        if (on == breakpoints.contains(breakpoint) || (on && breakpoints.size() >= MAX_BREAKPOINTS)) {
            return;
        }
        List<Breakpoint> next = new ArrayList<>(breakpoints);
        if (on) {
            next.add(breakpoint);
        } else {
            next.remove(breakpoint);
        }
        breakpoints = List.copyOf(next);
    }

    public List<Breakpoint> breakpoints() {
        return breakpoints;
    }

    /** Told of the event a breakpoint stopped at, as it is recorded — once, until {@link #clearHit}. */
    public void onBreakpoint(@Nullable Consumer<StateTreeTraceEvent> listener) {
        this.onBreakpoint = listener;
    }

    /** The event a breakpoint stopped at, until the run is let go on. */
    @Nullable
    public StateTreeTraceEvent hit() {
        return hit;
    }

    public void clearHit() {
        hit = null;
    }

    /**
     * Unreal's breakpoint test ({@code StateTreeDebuggerTypes.cpp:267-307}): a state or a task's Entered or Exited, a
     * transition's Applying. ⚠️ Tested as the event is written, not when the debugger reads it — Unreal's is found a frame or
     * more after, as its editor reads the trace, and the game is paused late (ue-debugger.md §6 #1).
     */
    private void checkBreakpoints(StateTreeTraceEvent event) {
        if (breakpoints.isEmpty() || hit != null || event.tree() == null) {
            return;
        }
        Breakpoint.Type type =
                switch (event.type()) {
                    case ON_ENTERED ->
                        event.kind() == Kind.STATE || event.kind() == Kind.TASK ? Breakpoint.Type.ON_ENTER : null;
                    case ON_EXITED ->
                        event.kind() == Kind.STATE || event.kind() == Kind.TASK ? Breakpoint.Type.ON_EXIT : null;
                    case ON_TRANSITION -> event.kind() == Kind.TRANSITION ? Breakpoint.Type.ON_TRANSITION : null;
                    default -> null;
                };
        if (type == null) {
            return;
        }
        UUID element =
                switch (event.kind()) {
                    case STATE -> event.tree().stateIdOf(event.index());
                    case TASK -> event.tree().nodeIdOf(event.index());
                    case TRANSITION -> event.tree().transitionIdOf(event.index());
                    default -> null;
                };
        if (element == null) {
            return;
        }
        for (Breakpoint breakpoint : breakpoints) {
            if (breakpoint.type() == type && breakpoint.element().equals(element)) {
                hit = event;
                if (onBreakpoint != null) {
                    onBreakpoint.accept(event);
                }
                return;
            }
        }
    }

    // ------------------------------------------------------------------------------------------------- reading

    /** Every event kept from {@code tick} on, oldest first. */
    public List<StateTreeTraceEvent> eventsFrom(long tick) {
        List<StateTreeTraceEvent> found = new ArrayList<>();
        Iterator<StateTreeTraceEvent> back = events.descendingIterator();
        while (back.hasNext()) {
            StateTreeTraceEvent event = back.next();
            if (event.tick() < tick) {
                break;
            }
            found.add(event);
        }
        return found.reversed();
    }

    @Override
    public String toString() {
        return "StateTreeTrace[" + events.size() + " events, execution " + execution + ", since " + since + "]";
    }

    /** The events, kind and type, one per line — for a test to compare a run against Unreal's nesting. */
    public static String outline(List<StateTreeTraceEvent> events) {
        StringBuilder out = new StringBuilder();
        int depth = 0;
        for (StateTreeTraceEvent event : events) {
            boolean closes = event.type() == StateTreeTraceEventType.POP
                    && (event.kind() == Kind.PHASE || event.kind() == Kind.STATE);
            if (closes) {
                depth = Math.max(0, depth - 1);
                continue;
            }
            out.append("  ".repeat(depth)).append(event.kind());
            if (event.kind() == Kind.PHASE) {
                out.append(' ').append(event.phase());
            } else if (event.type() != StateTreeTraceEventType.UNSET) {
                out.append(' ').append(event.type());
            }
            if (event.tree() != null && event.index() >= 0) {
                out.append(' ').append(Objects.requireNonNullElse(label(event), ""));
            }
            if (event.kind() == Kind.TASK) {
                out.append(" -> ").append(event.status());
            }
            if (event.kind() == Kind.LOG) {
                out.append(' ').append(event.text());
            }
            out.append('\n');
            boolean opens = event.type() == StateTreeTraceEventType.PUSH
                    && (event.kind() == Kind.PHASE || event.kind() == Kind.STATE);
            if (opens) {
                depth++;
            }
        }
        return out.toString();
    }

    @Nullable
    private static String label(StateTreeTraceEvent event) {
        StateTree tree = Objects.requireNonNull(event.tree());
        return switch (event.kind()) {
            case STATE, PHASE -> event.index() < tree.states.length ? tree.states[event.index()].name : null;
            case TASK, EVALUATOR, CONDITION ->
                event.index() < tree.nodes.length ? tree.nodes[event.index()].name : null;
            case TRANSITION ->
                event.target() >= 0 && event.target() < tree.states.length
                        ? "-> " + tree.states[event.target()].name
                        : null;
            default -> null;
        };
    }
}

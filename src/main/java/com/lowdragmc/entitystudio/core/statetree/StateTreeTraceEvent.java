package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.UpdatePhase;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>One thing a traced run did</b> — Unreal's trace event variant ({@code FStateTreeTraceEventVariantType},
 * {@code StateTreeTraceTypes.h:341-351}) as {@link StateTreeTrace} records it: what kind, what it says happened, and the element of
 * the tree it is about, by its compiled index in {@link #tree}.
 *
 * <p>Which fields mean something depends on the {@link Kind}:
 * <ul>
 *   <li>{@link Kind#INSTANCE} — the run starting ({@code PUSH}) or stopping ({@code POP}); {@link #tree} the root tree.</li>
 *   <li>{@link Kind#PHASE} — a phase scope opened or closed; {@link #phase}, and the state it is about in {@link #index} (or
 *       invalid).</li>
 *   <li>{@link Kind#LOG} — {@link #verbosity} and the message in {@link #text}.</li>
 *   <li>{@link Kind#STATE} — the state {@link #index}.</li>
 *   <li>{@link Kind#TASK}, {@link Kind#EVALUATOR}, {@link Kind#CONDITION} — the node {@link #index}, its data after the call in
 *       {@link #data}, what the node said of itself in {@link #text} (Unreal's custom trace text); a task's {@link #status}.</li>
 *   <li>{@link Kind#TRANSITION} — the transition {@link #index} ({@code -1} for one no asset holds), its target state
 *       {@link #target}, {@link #priority} and {@link #source}.</li>
 *   <li>{@link Kind#ACTIVE_STATES} — every frame's active states, root frame first, in {@link #frames}.</li>
 * </ul>
 *
 * @param seq       its place in the recording, counting from 1 — what tells a reading that overlaps the last apart
 * @param tick      the game tick it happened in
 * @param execution which run of the tree, counting from 1 — Unreal's "Execution #N", a new one each time the tree starts
 */
public record StateTreeTraceEvent(long seq, long tick, int execution, Kind kind, StateTreeTraceEventType type,
                                  UpdatePhase phase, @Nullable StateTree tree, int index, int target,
                                  StateTreeRunStatus status, TransitionPriority priority, SourceType source,
                                  Verbosity verbosity, @Nullable String text, @Nullable List<Property> data,
                                  @Nullable List<Frame> frames) {

    /** Unreal's variant types, but its property and node events (the first is only made by its UI, the second a base). */
    public enum Kind {
        INSTANCE,
        PHASE,
        LOG,
        STATE,
        TASK,
        EVALUATOR,
        CONDITION,
        TRANSITION,
        ACTIVE_STATES
    }

    /** Unreal's {@code EStateTreeTransitionSourceType} ({@code StateTreeExecutionTypes.h:587-593}). */
    public enum SourceType {
        UNSET("Unset"),
        ASSET("Asset"),
        EXTERNAL_REQUEST("External Request"),
        INTERNAL("Internal");

        public final String displayName;

        SourceType(String displayName) {
            this.displayName = displayName;
        }
    }

    /** The verbosities Unreal's debugger log events are written at, the ones its rows tell apart. */
    public enum Verbosity {
        VERBOSE,
        LOG,
        WARNING,
        ERROR
    }

    /**
     * One property of a node's data as it was at the event — Unreal's instance data exported as text, but kept as rows: its
     * nesting a depth rather than parentheses to parse back, so a value holding a comma or a bracket is not cut apart.
     */
    public record Property(int depth, String name, String value) {
    }

    /** One frame's active states, root first, in the tree the frame runs. */
    public record Frame(StateTree tree, int[] states) {
    }

    public boolean isPhase(UpdatePhase phase) {
        return kind == Kind.PHASE && this.phase == phase;
    }
}

package com.lowdragmc.entitystudio.core.statetree;

/**
 * <b>Where a binding reads from at run time</b> — Unreal's {@code FStateTreeDataHandle} ({@code StateTreeTypes.h},
 * {@code EStateTreeDataSourceType}): what kind of data and which one — a node index, a context item, a transition — and for
 * state-scoped data the state it belongs to.
 *
 * @param source      the kind of data
 * @param index       a node index, a context or external item, a transition index…
 * @param stateHandle the state the data belongs to, for state-scoped kinds; else invalid
 */
public record StateTreeDataHandle(Source source, int index, int stateHandle) {

    public static final StateTreeDataHandle NONE =
            new StateTreeDataHandle(Source.NONE, -1, StateTreeStateHandle.INVALID);

    public enum Source {
        NONE,
        /** An item of the tree's context; item 0 is the owner. */
        CONTEXT,
        /** An item of external data a node linked. */
        EXTERNAL,
        /** The tree's global parameters. */
        GLOBAL_PARAMETER,
        /** An evaluator's instance data. */
        EVALUATOR,
        /** A global task's instance data. */
        GLOBAL_TASK,
        /** A state task's instance data, in its state. */
        TASK,
        /** A condition's instance data — made fresh for the evaluation. */
        CONDITION,
        /** A consideration's instance data — made fresh for the evaluation. */
        CONSIDERATION,
        /** A state's parameters. */
        STATE_PARAMETER,
        /**
         * A subtree's parameters — its root's, which a frame finds where it was told to: the Linked state's that entered it,
         * or the root's own when it runs on its own (Unreal's {@code SubtreeParameterData}).
         */
        SUBTREE_PARAMETER,
        /** The event a state was entered with (its required event). */
        STATE_EVENT,
        /** The event a transition is being tested with. */
        TRANSITION_EVENT,
        /** A property function's result. */
        PROPERTY_FUNCTION
    }

    public static StateTreeDataHandle of(Source source, int index) {
        return new StateTreeDataHandle(source, index, StateTreeStateHandle.INVALID);
    }

    public static StateTreeDataHandle of(Source source, int index, int stateHandle) {
        return new StateTreeDataHandle(source, index, stateHandle);
    }

    public boolean isValid() {
        return source != Source.NONE;
    }
}

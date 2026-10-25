package com.lowdragmc.entitystudio.core.statetree;

/**
 * <b>The small enums and flags of a state tree</b> — Unreal's {@code StateTreeTypes.h} / {@code StateTreeExecutionTypes.h},
 * names and order kept (doc 52 §1).
 */
public final class StateTreeTypes {

    private StateTreeTypes() {
    }

    /** Unreal's {@code EStateTreeStateChangeType} ({@code StateTreeExecutionTypes.h:86-96}). */
    public enum StateChangeType {
        NONE,
        /** The state was entered or exited: a new instance, fresh data. */
        CHANGED,
        /** The state stays active and is re-selected: same instance, same data. */
        SUSTAINED
    }

    /** Unreal's {@code EStateTreeStateType} ({@code StateTreeTypes.h:153-169}). */
    public enum StateType {
        STATE,
        /** A state that only groups others — the runtime treats it as any state. */
        GROUP,
        /** Runs a subtree of the same asset. */
        LINKED,
        /** Runs another asset, in a frame of its own. */
        LINKED_ASSET,
        /** The root of a subtree, meant to be entered through a linked state; a transition to it is only warned about. */
        SUBTREE
    }

    /** Unreal's {@code EStateTreeStateSelectionBehavior} ({@code StateTreeTypes.h:172-198}). */
    public enum SelectionBehavior {
        /** Cannot be selected — and blocks every selection that would pass through it. */
        NONE,
        /** The state is the leaf of the selection, children or not. */
        TRY_ENTER_STATE,
        /** The first child, in order, that can be selected — a Behavior Tree selector. */
        TRY_SELECT_CHILDREN_IN_ORDER,
        TRY_SELECT_CHILDREN_AT_RANDOM,
        TRY_SELECT_CHILDREN_WITH_HIGHEST_UTILITY,
        TRY_SELECT_CHILDREN_AT_RANDOM_WEIGHTED_BY_UTILITY,
        /** Selects where its own transitions lead. */
        TRY_FOLLOW_TRANSITIONS
    }

    /** Unreal's {@code EStateTreeTaskCompletionType} ({@code StateTreeTasksStatus.h:16-22}): how tasks complete a state. */
    public enum TasksCompletion {
        /** Every considered task done. */
        ALL,
        /** One considered task done. */
        ANY
    }

    /** Unreal's {@code EStateTreeExpressionOperand}: how a condition joins the one before it. */
    public enum ExpressionOperand {
        COPY,
        AND,
        OR,
        /** Considerations only: the product. */
        MULTIPLY
    }

    /** Unreal's {@code EStateTreeConditionEvaluationMode} ({@code StateTreeExecutionTypes.h:99-111}): debugger forcing. */
    public enum ConditionEvaluationMode {
        EVALUATED,
        FORCED_TRUE,
        FORCED_FALSE
    }

    /** Unreal's {@code EStateTreeTransitionPriority} ({@code StateTreeTypes.h:245-272}); compared by order. */
    public enum TransitionPriority {
        NONE,
        LOW,
        NORMAL,
        MEDIUM,
        HIGH,
        CRITICAL;

        public boolean isAbove(TransitionPriority other) {
            return compareTo(other) > 0;
        }
    }

    /** Unreal's {@code EStateTreeSelectionFallback} ({@code StateTreeTypes.h:596-605}). */
    public enum SelectionFallback {
        NONE,
        /** When the target cannot be selected, its later siblings in order. */
        NEXT_SELECTABLE_SIBLING
    }

    /** Unreal's {@code EStateTreeTransitionChangeTypeRules} — a transition's "reactivate target state". */
    public enum ReactivateRule {
        DEFAULT,
        FORCE_CHANGED,
        /** ⚠️ Only works inside Try Follow Transitions, as Unreal's (the tree's rules are OR-ed back in elsewhere). */
        FORCE_SUSTAINED
    }

    /**
     * Unreal's {@code EStateTreeTransitionType} — what a transition is authored to go to, resolved to a state handle and a
     * fallback at compile ({@code StateTreeCompiler.cpp:2326-2447}).
     */
    public enum TransitionType {
        NONE,
        SUCCEEDED,
        FAILED,
        GOTO_STATE,
        NEXT_STATE,
        NEXT_SELECTABLE_STATE,
        PARENT,
        NEXT_PARENT,
        NEXT_SELECTABLE_PARENT
    }

    /**
     * Unreal's {@code EStateTreeUpdatePhase} ({@code StateTreeExecutionTypes.h:25-48}), in its order: the three a run is in
     * ({@link StateTreeExecutionState#currentPhase}) and the scopes the trace nests its events in ({@link StateTreeTrace}).
     *
     * <p>Two are never opened, as Unreal's default never writes them: {@link #TICKING_GLOBAL_TASKS} only when its cvar
     * {@code bTickGlobalNodesFollowingTreeHierarchy} is off — on, the globals tick inside Tick Tasks, as here
     * ({@code StateTreeExecutionContext.cpp:45, 1914-1929}); {@link #EVALUATE_UTILITY} only around considerations, which are not
     * traced, so it never has anything in it ({@code :5294}).
     */
    public enum UpdatePhase {
        UNSET("Unset"),
        START_TREE("Start Tree"),
        STOP_TREE("Stop Tree"),
        START_GLOBAL_TASKS("Start Global Tasks & Evaluators"),
        START_GLOBAL_TASKS_FOR_SELECTION("Start Global Tasks & Evaluators for selection"),
        STOP_GLOBAL_TASKS("Stop Global Tasks & Evaluators"),
        STOP_GLOBAL_TASKS_FOR_SELECTION("Stop Global Tasks & Evaluators for selection"),
        TICK_STATE_TREE("Tick State Tree"),
        APPLY_TRANSITIONS("Transition"),
        TICK_TRANSITIONS("Tick Transitions"),
        TRIGGER_TRANSITIONS("Trigger Transitions"),
        TICKING_GLOBAL_TASKS("Tick Global Tasks & Evaluators"),
        TICKING_TASKS("Tick Tasks"),
        TRANSITION_CONDITIONS("Transition conditions"),
        STATE_SELECTION("Try Enter"),
        TRY_SELECT_BEHAVIOR("Try Select Behavior"),
        ENTER_CONDITIONS("Enter conditions"),
        ENTER_STATES("Enter States"),
        EXIT_STATES("Exit States"),
        STATE_COMPLETED("State(s) Completed"),
        EVALUATE_UTILITY("Evaluate Utility");

        /** Unreal's display name — what its debugger writes on the phase's row. */
        public final String displayName;

        UpdatePhase(String displayName) {
            this.displayName = displayName;
        }
    }

    /** Unreal's {@code EStateTreeFinishTaskType}. */
    public enum FinishTaskType {
        SUCCEEDED,
        FAILED
    }

    /** Unreal's {@code EStateTreeNodeFormatting} ({@code StateTreeNodeBase.h:39-57}): how a description is to be written. */
    public enum NodeFormatting {
        /** Marked up, no nesting: {@code <b>…</>} bold (what the node does), {@code <s>…</>} subdued (the words between). */
        RICH_TEXT,
        /** Unformatted. */
        TEXT
    }

    /** Unreal's {@code EStateTreeTransitionTrigger} bit flags ({@code StateTreeTypes.h:216-242}). */
    public static final class TransitionTrigger {
        public static final int NONE = 0;
        public static final int ON_STATE_SUCCEEDED = 0x1;
        public static final int ON_STATE_FAILED = 0x2;
        public static final int ON_STATE_COMPLETED = 0x3;
        public static final int ON_TICK = 0x4;
        public static final int ON_EVENT = 0x8;
        public static final int ON_DELEGATE = 0x10;

        private TransitionTrigger() {
        }

        public static boolean hasAny(int trigger, int flags) {
            return (trigger & flags) != 0;
        }
    }

    /**
     * Unreal's {@code EStateTreeStateSelectionRules} bit flags ({@code StateTreeTypes.h:108-133}); the schema's default is
     * the first two.
     */
    public static final class SelectionRules {
        public static final int NONE = 0;
        /** A completed active state on the selection is created again — a new instance. */
        public static final int COMPLETED_TRANSITION_STATES_CREATE_NEW_STATES = 0x1;
        /** A completed ancestor of the transition's source fails the transition (only asserted in Unreal). */
        public static final int COMPLETED_STATE_BEFORE_TRANSITION_SOURCE_FAILS_TRANSITION = 0x2;
        /** The target and what it selects below are new instances even when already active. */
        public static final int RESELECTED_STATE_CREATES_NEW_STATES = 0x4;
        public static final int DEFAULT = COMPLETED_TRANSITION_STATES_CREATE_NEW_STATES
                | COMPLETED_STATE_BEFORE_TRANSITION_SOURCE_FAILS_TRANSITION;

        private SelectionRules() {
        }

        /** A transition's reactivate rule applied to {@code rules} — Unreal's {@code GetStateSelectionRulesForTransition}. */
        public static int forTransition(ReactivateRule rule, int rules) {
            return switch (rule) {
                case FORCE_CHANGED -> rules | RESELECTED_STATE_CREATES_NEW_STATES;
                case FORCE_SUSTAINED -> rules & ~RESELECTED_STATE_CREATES_NEW_STATES;
                case DEFAULT -> rules;
            };
        }
    }
}

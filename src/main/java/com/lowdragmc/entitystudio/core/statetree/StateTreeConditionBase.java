package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ConditionEvaluationMode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ExpressionOperand;

/**
 * <b>A condition: a state's way in, a transition's gate</b> — Unreal's {@code FStateTreeConditionBase}
 * ({@code StateTreeConditionBase.h:20-75}).
 *
 * <p>Conditions are joined left to right with {@link #operand}, and grouped by indent — "parentheses" — as Unreal's
 * expression is ({@link StateTreeExecutionContext}). Its instance data is made fresh from the defaults for every
 * evaluation and callback, as Unreal's evaluation-scope data is: nothing it writes there lasts.
 *
 * <p>Only an <i>enter</i> condition with {@link #hasShouldCallStateChangeEvents} gets {@link #enterState} /
 * {@link #exitState} / {@link #stateCompleted}.
 */
public abstract class StateTreeConditionBase extends StateTreeNodeBase {

    /** How it joins the condition before it; the first is always Copy. Set by the compiler from the editor node. */
    public ExpressionOperand operand = ExpressionOperand.AND;
    /** Next indent − this indent; set by the compiler. */
    public int deltaIndent = 0;
    /** The debugger's forcing. */
    public ConditionEvaluationMode evaluationMode = ConditionEvaluationMode.EVALUATED;
    public boolean hasShouldCallStateChangeEvents = false;
    public boolean shouldStateChangeOnReselect = true;

    /** Unreal's default: false. */
    public boolean testCondition(StateTreeExecutionContext context) {
        return false;
    }

    public void enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
    }

    public void exitState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
    }

    public void stateCompleted(StateTreeExecutionContext context, StateTreeRunStatus completionStatus,
                               StateTreeActiveStates completedActiveStates) {
    }
}

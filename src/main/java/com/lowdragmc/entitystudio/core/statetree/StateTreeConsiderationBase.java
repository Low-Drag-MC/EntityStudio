package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ExpressionOperand;

/**
 * <b>A consideration: one part of a state's utility score</b> — Unreal's {@code FStateTreeConsiderationBase}
 * ({@code StateTreeConsiderationBase.h}): a score in 0..1, joined with the others by {@link #operand} and indent (And = min,
 * Or = max, Multiply = product), the result times the state's weight. Read by the two utility selection behaviors.
 */
public abstract class StateTreeConsiderationBase extends StateTreeNodeBase {

    public ExpressionOperand operand = ExpressionOperand.AND;
    public int deltaIndent = 0;

    protected float getScore(StateTreeExecutionContext context) {
        return 0.0f;
    }

    /** {@code StateTreeConsiderationBase.cpp:14-17}: the score clamped to 0..1. */
    public final float getNormalizedScore(StateTreeExecutionContext context) {
        // FMath::Clamp: x < min ? min : (x < max ? x : max) — NaN becomes 1, as Unreal's
        float score = getScore(context);
        return score < 0.0f ? 0.0f : (score < 1.0f ? score : 1.0f);
    }
}

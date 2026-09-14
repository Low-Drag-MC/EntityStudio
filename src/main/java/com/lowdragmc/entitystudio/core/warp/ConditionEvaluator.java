package com.lowdragmc.entitystudio.core.warp;

/**
 * User code deciding a {@link ScriptCondition} — the counterpart of
 * {@code UMotionWarpingSwitchOffBlueprintableCondition::BP_Check}
 * ({@code MotionWarpingSwitchOffCondition.h:321-326}). The runtime binds a script's custom event.
 */
@FunctionalInterface
public interface ConditionEvaluator {

    /**
     * @param event the script event named on the condition
     * @return whether the condition holds; a condition nothing answers does not hold
     */
    boolean check(String event, ConditionContext ctx);
}

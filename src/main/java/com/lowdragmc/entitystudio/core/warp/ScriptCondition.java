package com.lowdragmc.entitystudio.core.warp;

/**
 * A condition user code decides — Unreal's {@code UMotionWarpingSwitchOffBlueprintableCondition}
 * ({@code MotionWarpingSwitchOffCondition.h:292-334}), answered here by a script event through the
 * {@link ConditionEvaluator} on the context. Nothing bound means it never holds.
 */
public final class ScriptCondition extends SwitchOffCondition {

    public final String event;

    public ScriptCondition(SwitchOffEffect effect, String event) {
        this(effect, event, true, 0);
    }

    public ScriptCondition(SwitchOffEffect effect, String event, boolean useWarpTargetAsLocation, int targetEntityId) {
        super(effect, useWarpTargetAsLocation, targetEntityId);
        this.event = event == null ? "" : event;
    }

    @Override
    public boolean check(ConditionContext ctx) {
        ConditionEvaluator scripts = ctx.scripts();
        return scripts != null && !event.isEmpty() && scripts.check(event, ctx);
    }

    @Override
    public String describe() {
        return "script '" + event + "'";
    }
}

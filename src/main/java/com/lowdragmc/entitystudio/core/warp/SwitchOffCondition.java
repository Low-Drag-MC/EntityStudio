package com.lowdragmc.entitystudio.core.warp;

/**
 * <b>A reason to stop, pause or change a warp while it runs</b> — Unreal's
 * {@code UMotionWarpingSwitchOffCondition} ({@code MotionWarpingSwitchOffCondition.h:59-119}),
 * which 5.8 ships as Experimental and this project ships as part of the feature: "stop pulling
 * toward the enemy once you are within a block of it" is not an edge case of a lunge, it is how
 * a lunge is tuned.
 *
 * <p>Attached to a warp target by name ({@link SwitchOffConditions}), judged every tick against a
 * {@link ConditionContext}, and applied through its {@link #effect}. Immutable, like a modifier:
 * one condition object may sit on several bodies.
 *
 * <p>A condition measures either the warp target it is attached to or another entity
 * ({@code bUseWarpTargetAsTargetLocation}); one that names neither is not valid and is skipped,
 * as Unreal's {@code IsConditionValid} skips it.
 */
public abstract class SwitchOffCondition {

    public final SwitchOffEffect effect;
    /** Measure against the warp target this condition sits on (true) or against {@link #targetEntityId}. */
    public final boolean useWarpTargetAsLocation;
    /** The entity measured against when not the warp target; 0 for none. */
    public final int targetEntityId;

    protected SwitchOffCondition(SwitchOffEffect effect, boolean useWarpTargetAsLocation, int targetEntityId) {
        this.effect = effect == null ? SwitchOffEffect.CANCEL_WARPING : effect;
        this.useWarpTargetAsLocation = useWarpTargetAsLocation;
        this.targetEntityId = Math.max(0, targetEntityId);
    }

    /** Whether there is anything to measure against — {@code IsConditionValid}. */
    public boolean isValid() {
        return useWarpTargetAsLocation || targetEntityId > 0;
    }

    /** Whether the condition holds this tick — {@code OnCheck}. */
    public abstract boolean check(ConditionContext ctx);

    /** One line for a listing — {@code ExtraDebugInfo}. */
    public abstract String describe();

    @Override
    public String toString() {
        return describe() + " -> " + effect;
    }
}

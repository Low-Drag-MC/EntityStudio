package com.lowdragmc.entitystudio.core.warp;

/**
 * User code that rewrites a tick's root motion — what {@link ScriptRootMotionModifier} calls, and
 * the counterpart of Unreal's {@code URootMotionModifier_Blueprintable::BP_ProcessRootMotion}
 * ({@code RootMotionModifier.h:524-537}). {@code core} cannot run a script, so the runtime binds
 * one of these on the {@link WarpContext} and a script's custom event is what answers.
 */
@FunctionalInterface
public interface RootMotionProcessor {

    /**
     * Rewrites {@code delta} in place.
     *
     * @param event the name the notify carries — which script event to run
     * @param delta {@code [dx, dy, dz]}, model space, this tick's translation; {@code ctx.yawDeltaDeg}
     *              is the rotation beside it
     * @return false when nothing answered, in which case the root motion is left as it was
     */
    boolean process(String event, WarpContext ctx, float[] delta);
}

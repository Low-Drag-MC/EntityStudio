package com.lowdragmc.entitystudio.core.notify;

/**
 * <b>The animation curves of the pose being played</b>, by name — Unreal's
 * {@code UAnimInstance::GetCurveValue}, as a notify sees it through its
 * {@link NotifyEnvironment}.
 *
 * <p>An animation blueprint answers with what its last update blended (the graph's named curves);
 * a plain clip player, which evaluates no curves, answers nothing. The advanced timed effect
 * forwards these into an FX's runtime slots, as Unreal's {@code TimedNiagaraEffectAdvanced} pushes
 * {@code AnimCurves} into Niagara user parameters.
 */
@FunctionalInterface
public interface CurveReader {

    /** No curves at all — what a player that evaluates none, or a server, offers. */
    CurveReader NONE = name -> Float.NaN;

    /** The curve's value as of the last update, or {@code NaN} when the pose has no curve of that name. */
    float curve(String name);
}

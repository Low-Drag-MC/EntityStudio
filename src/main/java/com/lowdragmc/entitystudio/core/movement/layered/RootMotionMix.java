package com.lowdragmc.entitystudio.core.movement.layered;

/**
 * <b>How one play of a montage moves the body</b> — what its {@link MontageRootMotionMove} is made
 * with: Unreal's per-play {@code MixMode} ({@code PlayMoverMontageCallbackProxy.cpp:111},
 * {@code AnimRootMotionMove->MixMode = MixMode}) and whether the mode may still turn the body under it.
 *
 * <p>Carried by the play ({@code MontageInstance.rootMotionMix}), by the request that starts its
 * travel on a predicting client ({@code MontageMoveIntentBlock}) and by the move itself, so a replay,
 * the server and a proxy all run the play the way it was made.
 *
 * @param mixMode how the travel combines with the mode's — {@link MoveMixMode#OVERRIDE_ALL} unless
 *                a play says otherwise, as Unreal's default argument is
 * @param turn    whether the mode's turn composes with the clip's
 */
public record RootMotionMix(MoveMixMode mixMode, RootMotionTurn turn) {

    /** What a play that says nothing gets: Unreal's {@code OverrideAll}, and the mover's own rule for turning. */
    public static final RootMotionMix DEFAULT =
            new RootMotionMix(MoveMixMode.OVERRIDE_ALL, RootMotionTurn.MOVER_SETTING);

    public RootMotionMix {
        mixMode = mixMode == null ? MoveMixMode.OVERRIDE_ALL : mixMode;
        turn = turn == null ? RootMotionTurn.MOVER_SETTING : turn;
    }
}

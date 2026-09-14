package com.lowdragmc.entitystudio.core.warp;

/**
 * <b>A notify that is a warp window.</b> What {@link MotionWarping#bind} looks for on a montage's
 * notifies and on the notifies of the clips inside it — Unreal's
 * {@code Cast<UAnimNotifyState_MotionWarping>(NotifyEvent.NotifyStateClass)}
 * ({@code MotionWarpingComponent.cpp:441}).
 *
 * <p>An interface rather than a class, because the notify types live one layer up (they are
 * {@code @Configurable}, which {@code core} draws nothing with) while the scan lives here. The
 * notify's begin and end are <b>not</b> what starts and ends the warp — see {@link MotionWarping}
 * for why the window is found by position instead.
 */
public interface WarpWindowSource {

    /**
     * The modifier this window applies, as an immutable definition. Built from the notify's
     * fields when asked; a montage is bound once per move, so the cost is one object per window
     * per play.
     */
    RootMotionModifier warpModifier();
}

package com.lowdragmc.entitystudio.core.notify;

/**
 * Which of a notify's four moments a {@link NotifyFire} is.
 *
 * <p>A point notify has one, {@link #POINT}. A state notify — one with a duration — has the other
 * three, in the order Unreal's {@code UAnimNotifyState} declares them: {@code NotifyBegin},
 * {@code NotifyTick}, {@code NotifyEnd} ({@code AnimNotifyState.h:74-76}).
 */
public enum NotifyPhase {
    /** The playhead crossed a point notify. */
    POINT,
    /** The playhead entered a state notify's window. {@link NotifyFire#totalDuration()} is set. */
    BEGIN,
    /** The playhead is inside the window, once per dispatch. {@link NotifyFire#frameDelta()} is set. */
    TICK,
    /** The playhead left the window, or the animation stopped. {@link NotifyFire#reachedEnd()} says which. */
    END
}

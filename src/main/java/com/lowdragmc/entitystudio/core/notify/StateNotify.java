package com.lowdragmc.entitystudio.core.notify;

import org.jetbrains.annotations.Nullable;

/**
 * A notify that is open over a window — Unreal's {@code UAnimNotifyState}
 * ({@code AnimNotifyState.h:74-76}). Its type is {@link NotifyKind#STATE}.
 *
 * <p><b>The state between begin and end is returned, not stored.</b> Unreal's timed effect
 * tags the component it spawned and searches for it again at {@code NotifyEnd}
 * ({@code AnimNotifyState_TimedNiagaraEffect.cpp:80-102}), because a const notify object has
 * nowhere to keep it. Here {@link #begin} hands back whatever the window needs — an effect
 * handle, a sound instance, nothing — and the dispatcher keeps it with the active window and
 * gives it back to {@link #tick} and {@link #end}. One notify, many entities, no shared field.
 *
 * @param <S> what one open window remembers; {@code Void} for a notify that remembers nothing
 */
public abstract class StateNotify<S> extends Notify {

    /**
     * The playhead entered the window. {@link NotifyContext#totalDuration()} is the window's length.
     *
     * @return this window's state, handed to {@link #tick} and {@link #end}; may be null
     */
    @Nullable
    public abstract S begin(NotifyContext ctx);

    /** Once per dispatch while inside the window. {@link NotifyContext#frameDelta()} is the step. */
    public void tick(NotifyContext ctx, @Nullable S state) {
    }

    /**
     * The playhead left the window, or the animation stopped inside it —
     * {@link NotifyContext#reachedEnd()} says which.
     */
    public abstract void end(NotifyContext ctx, @Nullable S state);
}

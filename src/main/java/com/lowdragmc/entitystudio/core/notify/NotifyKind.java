package com.lowdragmc.entitystudio.core.notify;

/**
 * Which of Unreal's two notify shapes a {@link NotifyType} is — the split between
 * {@code UAnimNotify} and {@code UAnimNotifyState} ({@code AnimNotify.h:85} / {@code AnimNotifyState.h:74-76}).
 *
 * <p>Decided by the <b>type</b>, never by the duration an author happened to type. The previous
 * design read {@code duration > 0} as "this is a window", which meant every handler had to
 * implement all four phases and hope the author's number matched its intent, and a window-only
 * behaviour could be placed as a point that silently did nothing.
 */
public enum NotifyKind {
    /** Fires once as the playhead crosses its time: {@link InstantNotify#notify}. */
    INSTANT,
    /** Opens over a window: {@link StateNotify#begin}, then {@link StateNotify#tick} every dispatch inside it, then {@link StateNotify#end}. */
    STATE
}

package com.lowdragmc.entitystudio.core.notify;

/**
 * Which of Unreal's two notify shapes a {@link NotifyType} is — the split between
 * {@code UAnimNotify} and {@code UAnimNotifyState}.
 *
 * <p>Decided by the type, never by the duration an author happened to type. Reading
 * {@code duration > 0} as "this is a window" (an earlier design) meant every handler had to
 * implement all four phases and hope the author's number matched its intent, and a window-only
 * behaviour could be placed as a point that silently did nothing.
 */
public enum NotifyKind {
    /** Fires once as the playhead crosses its time: {@link InstantNotify#notify}. */
    INSTANT,
    /** Opens over a window: {@link StateNotify#begin}, then {@link StateNotify#tick} every dispatch inside it, then {@link StateNotify#end}. */
    STATE
}

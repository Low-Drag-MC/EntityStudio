package com.lowdragmc.entitystudio.core.notify;

/**
 * A notify that fires once as the playhead crosses it — Unreal's {@code UAnimNotify}
 * ({@code AnimNotify.h:85}). Its type is {@link NotifyKind#INSTANT}.
 */
public abstract class InstantNotify extends Notify {

    /**
     * {@code UAnimNotify::Notify(MeshComp, Animation, EventReference)}: everything those three
     * arguments carry is on the context. On the game thread, after the update that crossed it.
     */
    public abstract void notify(NotifyContext ctx);
}

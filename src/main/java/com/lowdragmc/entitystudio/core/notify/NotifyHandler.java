package com.lowdragmc.entitystudio.core.notify;

import net.minecraft.nbt.CompoundTag;

/**
 * What a notify <b>does</b> when it is not simply named — Unreal's {@code UAnimNotify} and
 * {@code UAnimNotifyState} in one interface, because a handler that has a duration is one that
 * answers the state calls and a handler that has none answers {@link #notify}.
 *
 * <p><b>Shared, not per instance.</b> Unreal is explicit about this: "We don't instance UAnimNotify
 * objects along with the animations they belong to" ({@code AnimNotify.h:109-110}) — the object
 * lives on the asset and every mesh playing that asset calls the same one, with the mesh handed in
 * as an argument. This is the same: the handler is a field of the {@link NotifyEvent} in the clip,
 * a thousand entities playing the clip call it a thousand times, and <b>anything per entity has to
 * come from the {@link NotifyContext}</b>, never be kept on the handler. A handler that stores
 * "which entity I last saw" is a handler that is wrong for 999 of them.
 *
 * <p><b>Which thread.</b> The game thread, always: the client's render thread after the frame's
 * parallel work has been joined, the server's tick thread. That is what makes it legal for a handler
 * to touch the world, and it is the whole reason notifies are queued during the update and fired
 * after it rather than fired from wherever the playhead happened to cross them — see
 * {@link NotifyDispatcher}.
 *
 * <p><b>Two ways to be one.</b> Register a kind with {@link NotifyHandlers#register} and implement
 * this directly, or extend {@code runtime/notify/ConfiguredNotifyHandler}, which turns
 * {@code @Configurable} fields into both the inspector rows and the saved form so a kind is one
 * class with no codec of its own.
 */
public interface NotifyHandler {

    /** The kind this is — what the clip file names, and what an editor lists. */
    NotifyHandlerType<?> type();

    /** A point notify crossed. Not called for a state notify. */
    default void notify(NotifyContext ctx) {
    }

    /** The playhead entered a state notify's window; {@link NotifyContext#totalDuration()} is set. */
    default void begin(NotifyContext ctx) {
    }

    /** Inside the window, once per dispatch; {@link NotifyContext#frameDelta()} is set. */
    default void tick(NotifyContext ctx) {
    }

    /** Left the window, or the animation stopped; {@link NotifyContext#reachedEnd()} says which. */
    default void end(NotifyContext ctx) {
    }

    /**
     * Routes one {@link NotifyFire} to the method for its phase. The one place the four are told
     * apart, so a dispatcher never switches on a phase itself.
     */
    default void fire(NotifyContext ctx) {
        switch (ctx.phase()) {
            case POINT -> notify(ctx);
            case BEGIN -> begin(ctx);
            case TICK -> tick(ctx);
            case END -> end(ctx);
        }
    }

    /**
     * Whether this kind is <b>always</b> a branching point when placed on a montage — Unreal's
     * {@code bIsNativeBranchingPoint} ({@code AnimNotify.h:122-123}), which is how
     * {@code UAnimNotify_PlayMontageNotify} guarantees it runs at the exact position rather than at
     * the end of the frame. A plain clip ignores it.
     */
    default boolean isNativeBranchingPoint() {
        return false;
    }

    /**
     * Whether an editor preview should run this handler as its playhead crosses the notify —
     * Unreal's {@code bShouldFireInEditor} ({@code AnimNotify.h:69-71}), asked by the dispatcher
     * only when it has been told it is previewing. A handler that plays a sound wants yes; one that
     * deals damage wants no.
     */
    default boolean shouldFireInEditor() {
        return true;
    }

    /** This handler's own settings, for the clip file. The kind itself is written beside it by the codec. */
    CompoundTag save();

    /** The inverse of {@link #save}, on an instance {@link NotifyHandlerType#create} just made. */
    void load(CompoundTag tag);

    /** An independent instance with the same settings — what an editor's copy/paste and undo need. */
    default NotifyHandler copy() {
        NotifyHandler made = type().create();
        made.load(save());
        return made;
    }
}

package com.lowdragmc.entitystudio.core.animgraph;

/**
 * A state-machine state change emitted during {@link AnimGraphInstance#update}. Buffered on the
 * instance and drained by the host ({@link AnimGraphInstance#drainEvents}); the buffer is cleared at
 * the start of each update.
 *
 * <p>Clip notifies used to travel this buffer too. They have their own path now —
 * {@link com.lowdragmc.entitystudio.core.notify.NotifyQueue} into
 * {@link com.lowdragmc.entitystudio.core.notify.NotifyDispatcher} — because a notify is delivered
 * to code that may touch the world, and the moment and thread that happens on is a decision this
 * buffer was never built to make.
 */
public record GraphEvent(Kind kind, String name) {

    public enum Kind {
        /** {@code name} = state name; fired when the state becomes the transition target (blend-in starts). */
        STATE_ENTER,
        /** {@code name} = state name; fired when the state has fully faded out (transition completed). */
        STATE_EXIT
    }
}

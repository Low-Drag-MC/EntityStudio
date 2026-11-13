package com.lowdragmc.entitystudio.core.animgraph;

/**
 * A state-machine state change emitted during {@link AnimGraphInstance#update}, buffered on the instance and cleared at
 * the start of each update.
 *
 * <p>Nothing in the game reads it: {@link AnimGraphInstance#drainEvents} is called only by tests, to assert what a
 * state machine did. Kept because that is the only way a test can see a transition, and a host hanging a sound or a
 * script off entering a state would be its next consumer.
 *
 * <p>Clip notifies do not travel here. They have their own path,
 * {@link com.lowdragmc.entitystudio.core.notify.NotifyQueue} into
 * {@link com.lowdragmc.entitystudio.core.notify.NotifyDispatcher}, because a notify reaches code that may touch the
 * world, and when and on which thread that happens is a decision this buffer was never built to make.
 */
public record GraphEvent(Kind kind, String name) {

    public enum Kind {
        /** {@code name} = state name; fired when the state becomes the transition target (blend-in starts). */
        STATE_ENTER,
        /** {@code name} = state name; fired when the state has fully faded out (transition completed). */
        STATE_EXIT
    }
}

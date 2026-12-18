package com.lowdragmc.entitystudio.core.util;

/**
 * A listener that can be taken back out — what {@link MulticastDelegate#add} hands back.
 * Closing it twice is harmless.
 */
@FunctionalInterface
public interface Subscription extends AutoCloseable {

    /** Stops the listener hearing anything more. */
    @Override
    void close();

    /** A subscription to nothing, for a caller that had nothing to subscribe to. */
    Subscription NONE = () -> {};

    /**
     * {@code remove} run on the first close only: for a listener kept in a plain list, where removing it again would
     * take out another registration of the same listener.
     */
    static Subscription once(Runnable remove) {
        return new Subscription() {
            private boolean closed;

            @Override
            public void close() {
                if (!closed) {
                    closed = true;
                    remove.run();
                }
            }
        };
    }
}

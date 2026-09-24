package com.lowdragmc.entitystudio.core.util;

/**
 * <b>A listener that can be taken back out</b> — what {@link MulticastDelegate#add} hands back.
 * Closing it twice is harmless.
 */
@FunctionalInterface
public interface Subscription extends AutoCloseable {

    /** Stops the listener hearing anything more. */
    @Override
    void close();

    /** A subscription to nothing, for a caller that had nothing to subscribe to. */
    Subscription NONE = () -> {
    };
}

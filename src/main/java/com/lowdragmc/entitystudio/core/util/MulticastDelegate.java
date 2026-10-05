package com.lowdragmc.entitystudio.core.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.function.Consumer;

/**
 * <b>One event, and everybody who asked to hear it</b> — Unreal's multicast delegate, which is what
 * {@code OnComponentBeginOverlap}, {@code OnActorHit} and {@code OnTakeAnyDamage} are.
 * {@link #add} hands back the {@link Subscription} that takes the listener out again.
 *
 * <p>⚠️ A listener that subscribes or unsubscribes while it is being told — a trigger that switches
 * itself off, a handler that only wants the first call — changes the list for the <b>next</b>
 * broadcast, never the one in progress: the array is replaced, not edited.
 *
 * <p>⚠️ One listener throwing does not stop the others hearing it — an exception, or a {@link LinkageError}: a
 * listener reaching a class that is not there (an optional mod missing) is that listener broken and nothing else. Any
 * other {@code Error} goes on out.
 *
 * <p>⚠️ Each {@link #add} is its own slot, so one listener added twice is two subscriptions, and
 * closing one of them — however many times — never takes out the other.
 */
public final class MulticastDelegate<T> {

    private static final Logger LOGGER = LoggerFactory.getLogger(MulticastDelegate.class);
    private static final Slot[] NONE = new Slot[0];

    /** One {@link #add}: what the subscription takes out, by identity. */
    private record Slot(Consumer<?> listener) {
    }

    private volatile Slot[] slots = NONE;

    public Subscription add(Consumer<? super T> listener) {
        if (listener == null) {
            return Subscription.NONE;
        }
        Slot slot = new Slot(listener);
        synchronized (this) {
            Slot[] grown = Arrays.copyOf(slots, slots.length + 1);
            grown[slots.length] = slot;
            slots = grown;
        }
        return () -> remove(slot);
    }

    private synchronized void remove(Slot slot) {
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] == slot) {
                Slot[] shrunk = new Slot[slots.length - 1];
                System.arraycopy(slots, 0, shrunk, 0, i);
                System.arraycopy(slots, i + 1, shrunk, i, slots.length - i - 1);
                slots = shrunk;
                return;
            }
        }
    }

    public boolean isEmpty() {
        return slots.length == 0;
    }

    /**
     * Takes every listener out — Unreal's {@code Clear}: what a delegate told once and for all does once it has told
     * them. A broadcast in progress still tells those it began with.
     */
    public synchronized void clear() {
        slots = NONE;
    }

    public int size() {
        return slots.length;
    }

    @SuppressWarnings("unchecked")
    public void broadcast(T event) {
        Slot[] told = slots;
        for (Slot slot : told) {
            try {
                ((Consumer<T>) slot.listener()).accept(event);
            } catch (RuntimeException | LinkageError e) {
                LOGGER.error("[es] a listener threw on {}", event, e);
            }
        }
    }
}

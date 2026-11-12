package com.lowdragmc.entitystudio.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/** The delegate every collision event goes out on — the rules a listener can lean on. */
class MulticastDelegateTest {

    @Test
    void everyListenerHearsItInTheOrderTheySubscribed() {
        MulticastDelegate<String> delegate = new MulticastDelegate<>();
        List<String> heard = new ArrayList<>();
        delegate.add(event -> heard.add("a:" + event));
        delegate.add(event -> heard.add("b:" + event));
        delegate.broadcast("x");
        assertEquals(List.of("a:x", "b:x"), heard);
    }

    @Test
    void aClosedSubscriptionHearsNothingAndClosingTwiceIsHarmless() {
        MulticastDelegate<String> delegate = new MulticastDelegate<>();
        List<String> heard = new ArrayList<>();
        Subscription first = delegate.add(event -> heard.add("a"));
        delegate.add(event -> heard.add("b"));
        first.close();
        first.close();
        delegate.broadcast("x");
        assertEquals(List.of("b"), heard);
        assertEquals(1, delegate.size());
    }

    /**
     * ⚠️ One listener added twice is two subscriptions: closing the first — twice — leaves the second.
     * Taking out "the first slot holding this listener" would take the second one on the repeat close.
     */
    @Test
    void closingOneOfTwoSubscriptionsOfTheSameListenerLeavesTheOther() {
        MulticastDelegate<String> delegate = new MulticastDelegate<>();
        List<String> heard = new ArrayList<>();
        Consumer<String> listener = heard::add;
        Subscription first = delegate.add(listener);
        delegate.add(listener);
        first.close();
        first.close();
        delegate.broadcast("x");
        assertEquals(List.of("x"), heard);
        assertEquals(1, delegate.size());
    }

    /**
     * ⚠️ A listener that unsubscribes itself — or another — from inside the event changes the NEXT
     * broadcast, not this one: the one in progress still reaches everybody who was there when it
     * started.
     */
    @Test
    void unsubscribingDuringABroadcastChangesOnlyTheNextOne() {
        MulticastDelegate<String> delegate = new MulticastDelegate<>();
        List<String> heard = new ArrayList<>();
        Subscription[] second = new Subscription[1];
        delegate.add(event -> {
            heard.add("a:" + event);
            second[0].close();
        });
        second[0] = delegate.add(event -> heard.add("b:" + event));
        delegate.broadcast("1");
        delegate.broadcast("2");
        assertEquals(List.of("a:1", "b:1", "a:2"), heard);
    }

    @Test
    void oneListenerThrowingDoesNotSilenceTheRest() {
        MulticastDelegate<String> delegate = new MulticastDelegate<>();
        List<String> heard = new ArrayList<>();
        delegate.add(event -> {
            throw new IllegalStateException("a listener's own bug");
        });
        delegate.add(event -> heard.add("b"));
        delegate.broadcast("x");
        assertEquals(List.of("b"), heard);
    }

    /** ⚠️ Nor one reaching a class that is not there — an optional mod missing is that listener broken, and no more. */
    @Test
    void oneListenerMissingAClassDoesNotSilenceTheRest() {
        MulticastDelegate<String> delegate = new MulticastDelegate<>();
        List<String> heard = new ArrayList<>();
        delegate.add(event -> {
            throw new NoClassDefFoundError("com/example/missing/Class");
        });
        delegate.add(event -> heard.add("b"));
        delegate.broadcast("x");
        assertEquals(List.of("b"), heard);
    }

    @Test
    void aNullListenerSubscribesToNothing() {
        MulticastDelegate<String> delegate = new MulticastDelegate<>();
        Subscription none = delegate.add(null);
        none.close();
        assertTrue(delegate.isEmpty());
    }

    /**
     * ⭐ A listener that throws a checked exception it never declared — Kotlin has no checked exceptions, so a mod
     * written in it does — is caught like any other: the listeners after it still hear.
     */
    @Test
    void aCheckedExceptionThrownSneakilyStopsNoOtherListener() {
        MulticastDelegate<String> delegate = new MulticastDelegate<>();
        List<String> heard = new ArrayList<>();
        delegate.add(event -> sneaky(new IOException("from a mod")));
        delegate.add(event -> heard.add("after"));
        delegate.broadcast("x");
        assertEquals(List.of("after"), heard);
    }

    /** ⭐ Of two throws, an Error nobody should catch leads whenever it came; a missing class does not. */
    @Test
    void anErrorNobodyShouldCatchLeadsWhereverItCame() {
        RuntimeException plain = new IllegalStateException("plain");
        StackOverflowError grave = new StackOverflowError();
        Throwable led = Thrown.first(plain, grave);
        assertTrue(led == grave, "the overflow leads");
        assertTrue(Arrays.asList(grave.getSuppressed()).contains(plain), "the plain one under it");
        RuntimeException other = new IllegalArgumentException("other");
        NoClassDefFoundError missing = new NoClassDefFoundError("a mod's");
        assertTrue(Thrown.first(other, missing) == other, "a missing class does not lead");
        assertTrue(
                Thrown.first(new StackOverflowError(), new OutOfMemoryError()) instanceof StackOverflowError,
                "between two of them, the first");
    }

    @SuppressWarnings("unchecked")
    private static <E extends Throwable> void sneaky(Throwable thrown) throws E {
        throw (E) thrown;
    }
}

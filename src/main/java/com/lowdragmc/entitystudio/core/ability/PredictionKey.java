package com.lowdragmc.entitystudio.core.ability;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * <b>A prediction key</b> — Unreal's {@code FPredictionKey} ({@code GameplayPrediction.h:296–414}):
 * the number a client stamps on what it did ahead of the server, so the server can say which of
 * those things it agreed with.
 *
 * <p>A client makes one when it starts predicting (an ability activating, a target confirmed) and
 * sends it with the request; everything it did in the meantime is registered against it
 * ({@link PredictionKeyDelegates}); the server runs the same thing under the same key and either
 * <b>rejects</b> it or <b>acknowledges</b> it on the owner-only wire, which is when the client drops
 * its own copies of what it predicted.
 *
 * <p>Two counters, as in Unreal: one for keys a client makes, one for keys the server makes when
 * nobody predicted ({@code ServerInitiated}) — kept apart "so the server and client aren't
 * synchronised in terms of key generation, or it can hide bugs" ({@code GameplayPrediction.cpp:241}).
 * A server key is never acknowledged and cannot be predicted under.
 *
 * <p>⚠️ An {@code int} where Unreal has an {@code int16}: the counter wraps back to 1 at the top
 * either way, and a wider one only makes that later.
 */
public final class PredictionKey {

    /** No key — what an action nobody predicted carries. */
    public static final PredictionKey NONE = new PredictionKey(0, 0, false);

    private static final AtomicInteger CLIENT_KEYS = new AtomicInteger();
    private static final AtomicInteger SERVER_KEYS = new AtomicInteger();

    private final int current;
    private final int base;
    private final boolean serverInitiated;

    public PredictionKey(int current, int base, boolean serverInitiated) {
        this.current = current;
        this.base = base;
        this.serverInitiated = serverInitiated;
    }

    /** The key itself — what travels, and what everything predicted under it is filed by. */
    public int current() {
        return current;
    }

    /**
     * The first key of the chain this one depends on, or 0 — Unreal's {@code Base}. Local only: it
     * never travels and it takes no part in equality.
     */
    public int base() {
        return base;
    }

    public boolean isServerInitiated() {
        return serverInitiated;
    }

    /** Any key at all. */
    public boolean isValidKey() {
        return current > 0;
    }

    /** A key this client made — the only kind the server acknowledges. */
    public boolean isLocalClientKey() {
        return current > 0 && !serverInitiated;
    }

    /** Whether more may be predicted under this key — Unreal's {@code IsValidForMorePrediction}. */
    public boolean isValidForMorePrediction() {
        return isLocalClientKey();
    }

    /**
     * A new key on a client, none on the authority — Unreal's {@code CreateNewPredictionKey}
     * ({@code GameplayPrediction.cpp:223–233}): "we should never generate prediction keys on the
     * authority".
     */
    public static PredictionKey createNewPredictionKey(boolean authority) {
        return authority ? NONE : new PredictionKey(nextClientKey(), 0, false);
    }

    /** A key the server makes for something nobody predicted; none on a client. */
    public static PredictionKey createNewServerInitiatedKey(boolean authority) {
        return authority ? new PredictionKey(next(SERVER_KEYS), 0, true) : NONE;
    }

    /**
     * The next key in this one's chain — Unreal's {@code GenerateDependentPredictionKey}
     * ({@code GameplayPrediction.cpp:199–221}), which mutates in place where this returns the key.
     *
     * <p>A server key has no chain and comes back as itself. Otherwise the new key remembers the
     * chain's first key as its base and is tied to this one: if this is rejected, so is the new
     * one; if the new one is acknowledged, so is this ({@link PredictionKeyDelegates#addDependency}).
     */
    public PredictionKey generateDependentPredictionKey() {
        if (serverInitiated) {
            return this;
        }
        PredictionKey next = new PredictionKey(nextClientKey(), base == 0 ? current : base, false);
        if (current > 0) {
            PredictionKeyDelegates.addDependency(next.current, current);
        }
        return next;
    }

    /**
     * A fresh client key number — one counter for the whole process, which is what makes a key from
     * an ability and a key from a script's own montage play never the same number.
     */
    public static int nextClientKey() {
        return next(CLIENT_KEYS);
    }

    private static int next(AtomicInteger counter) {
        int key = counter.incrementAndGet();
        if (key <= 0) {
            counter.set(1);
            return 1;
        }
        return key;
    }

    /** Equal when the key and its kind are — Unreal's equality, which ignores {@code Base}. */
    @Override
    public boolean equals(Object other) {
        return other instanceof PredictionKey key && key.current == current
                && key.serverInitiated == serverInitiated;
    }

    @Override
    public int hashCode() {
        return current * 31 + (serverInitiated ? 1 : 0);
    }

    @Override
    public String toString() {
        return (serverInitiated ? "server:" : "") + current + (base > 0 ? " (base " + base + ")" : "");
    }
}

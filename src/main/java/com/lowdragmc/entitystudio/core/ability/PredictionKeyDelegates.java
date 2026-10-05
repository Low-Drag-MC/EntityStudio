package com.lowdragmc.entitystudio.core.ability;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>What to do when the server decides</b> — Unreal's {@code FPredictionKeyDelegates}
 * ({@code GameplayPrediction.h:435–467}, {@code .cpp:257–380}): per key, what to undo if it is
 * rejected and what to drop if it is acknowledged ("caught up"). A predicted cost is removed on
 * either; a predicted montage is stopped on rejection.
 *
 * <p>One table for the whole process, as Unreal's is — keys come from one counter per process, so
 * they cannot collide, and a single-player world's integrated server never files anything here
 * (the authority predicts nothing). Synchronised because both of that world's threads may still ask.
 *
 * <p>⚠️ Firing removes the entry <b>before</b> running it, as Unreal's {@code Reject} and
 * {@code CatchUpTo} do: a callback that settles a dependent key re-enters here, and a dependency
 * chain would otherwise run round in a circle.
 */
public final class PredictionKeyDelegates {

    private static final Map<Integer, Delegates> MAP = new HashMap<>();

    private static final class Delegates {
        final List<Runnable> rejected = new ArrayList<>(1);
        final List<Runnable> caughtUp = new ArrayList<>(1);
    }

    private PredictionKeyDelegates() {
    }

    /** Runs {@code action} if {@code key} is rejected. */
    public static synchronized void newRejectedDelegate(int key, Runnable action) {
        MAP.computeIfAbsent(key, k -> new Delegates()).rejected.add(action);
    }

    /** Runs {@code action} when the server acknowledges {@code key}. */
    public static synchronized void newCaughtUpDelegate(int key, Runnable action) {
        MAP.computeIfAbsent(key, k -> new Delegates()).caughtUp.add(action);
    }

    /** Runs {@code action} on whichever comes first — Unreal's {@code NewRejectOrCaughtUpDelegate}. */
    public static synchronized void newRejectOrCaughtUpDelegate(int key, Runnable action) {
        Delegates delegates = MAP.computeIfAbsent(key, k -> new Delegates());
        delegates.caughtUp.add(action);
        delegates.rejected.add(action);
    }

    /**
     * Runs {@code key}'s rejection callbacks <b>without</b> settling it — Unreal's
     * {@code BroadcastRejectedDelegate}, which is what a client does when the server says an
     * activation failed: the entry stays until the key is acknowledged or dropped.
     */
    public static void broadcastRejectedDelegate(int key) {
        List<Runnable> actions;
        synchronized (PredictionKeyDelegates.class) {
            Delegates delegates = MAP.get(key);
            actions = delegates == null ? List.of() : List.copyOf(delegates.rejected);
        }
        runEach(actions);
    }

    /** Settles {@code key} as rejected: its rejection callbacks run and it is forgotten. */
    public static void reject(int key) {
        Delegates delegates;
        synchronized (PredictionKeyDelegates.class) {
            delegates = MAP.remove(key);
        }
        if (delegates != null) {
            runEach(delegates.rejected);
        }
    }

    /**
     * Settles {@code key} as acknowledged: its caught-up callbacks run and it is forgotten. ⚠️ That
     * key only, as Unreal's — the keys before it are reached through their dependencies.
     */
    public static void catchUpTo(int key) {
        Delegates delegates;
        synchronized (PredictionKeyDelegates.class) {
            delegates = MAP.remove(key);
        }
        if (delegates != null) {
            runEach(delegates.caughtUp);
        }
    }

    /**
     * ⚠️ Each callback whatever another throws — an exception, or a class it reaches that is not there — said once: the
     * entry is already forgotten, so one that stopped the rest lost them for good (a predicted effect never taken off, a
     * predicted cue left on), and whoever settled the key — a client hearing its start was refused, its state read —
     * went no further. Unreal runs each on its own ({@code GameplayPrediction.cpp:323-355}). Any other {@code Error}
     * goes on out.
     */
    private static void runEach(List<Runnable> actions) {
        for (Runnable action : actions) {
            try {
                action.run();
            } catch (RuntimeException | LinkageError e) {
                StackTraceElement[] at = e.getStackTrace();
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn("prediction-callback-threw-" + e.getClass().getName()
                                + "@" + (at.length == 0 ? "?" : at[0].toString()), e,
                        "something waiting on a prediction being settled threw; the others are run all the same");
            }
        }
    }

    /**
     * Ties {@code thisKey} to the key it was made from — Unreal's {@code AddDependency} at its
     * default ({@code AbilitySystem.PredictionKey.DepChainBehavior = 1}): an earlier key rejected
     * rejects this one; this one acknowledged acknowledges the earlier one; and, the legacy half
     * still on by default, the earlier one acknowledged acknowledges this one.
     */
    public static void addDependency(int thisKey, int dependsOn) {
        newRejectedDelegate(dependsOn, () -> reject(thisKey));
        newCaughtUpDelegate(thisKey, () -> catchUpTo(dependsOn));
        newCaughtUpDelegate(dependsOn, () -> catchUpTo(thisKey));
    }

    /**
     * Forgets keys the server is evidently never going to acknowledge — Unreal's stale sweep on
     * every acknowledgement ({@code GameplayPrediction.cpp:616–683}), at its default behaviour
     * (drop, without running anything): a key further than {@code maxLag} from the one just
     * acknowledged was created and never sent.
     */
    public static void dropStale(int acknowledged, int maxLag) {
        synchronized (PredictionKeyDelegates.class) {
            MAP.keySet().removeIf(key -> Math.abs(key - acknowledged) > maxLag);
        }
    }

    /** Whether anything is waiting on {@code key}. */
    public static synchronized boolean isPending(int key) {
        return MAP.containsKey(key);
    }

    /** Forgets everything — a world left, or a test starting clean. */
    public static synchronized void clear() {
        MAP.clear();
    }
}

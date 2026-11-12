package com.lowdragmc.entitystudio.core.movement;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Somewhere for the pieces of a mover to leave each other what they worked out</b> — Unreal's
 * {@code UMoverBlackboard} ({@code MoverBlackboard.h}): "a simple generic map that can store any
 * type, used as a way for decoupled systems to store calculations or transient state data that isn't
 * necessary to reconstitute the movement simulation".
 *
 * <p>The floor walking last stood on, for the falling mode, a layered move and an ability to read
 * without asking the world again; a Java mode's own cache, for a Java move that knows its key. Named
 * keys, so two systems that have never heard of each other can meet at one — see
 * {@link CommonBlackboard} for the ones this package writes.
 *
 * <h2>⚠️ Not state</h2>
 *
 * <p>Nothing here replicates or is saved, and a correction does not restore it: the mover
 * {@linkplain #invalidate(InvalidationReason) invalidates} the whole board before it replays, as
 * Unreal's state machine does on a rollback. So what goes here must be something the simulation
 * can do without — work it out again, or carry on without it — and never the only record of
 * anything. What a replay has to reproduce belongs in {@link MoveState}, where a snapshot takes it.
 *
 * <p>⚠️ Unreal copies values in and out; Java hands references. So a value is <b>shared</b>: one a
 * writer keeps updating in place ({@link #getOrAdd}, as the floor result is) is read live, and one
 * {@link #set} as a snapshot must not be changed by anybody afterwards.
 */
public final class MoverBlackboard {

    /** Why the board is being cleared — Unreal's {@code EInvalidationReason}. */
    public enum InvalidationReason {
        /** Everything goes. */
        FULL_RESET,
        /**
         * The simulation was rewound. Unreal's board clears everything for this too — its own note:
         * "TODO: Support other reasons" — and so does this one.
         */
        ROLLBACK
    }

    private final Map<String, Object> objects = new HashMap<>();

    /**
     * The value under {@code name} if there is one and it is a {@code type} — Unreal's
     * {@code TryGet}.
     *
     * @return null when there is none, or it is something else
     */
    @Nullable
    public <T> T tryGet(String name, Class<T> type) {
        Object found = objects.get(name);
        return type.isInstance(found) ? type.cast(found) : null;
    }

    /**
     * The value under {@code name}, made by {@code create} and stored first if there is none — the
     * {@code GetOrAdd} Unreal's own header has as a TODO.
     *
     * <p>How a value that is updated every tick is kept without allocating one every tick: the
     * writer fills in what this returns, and the next tick it gets the same object back. A reader
     * then holds the live value — see {@link FloorCheckResult}.
     */
    public <T> T getOrAdd(String name, Class<T> type, Supplier<T> create) {
        T found = tryGet(name, type);
        if (found == null) {
            found = create.get();
            objects.put(name, found);
        }
        return found;
    }

    /** Whether anything is stored under {@code name} — Unreal's {@code Contains}. */
    public boolean contains(String name) {
        return objects.containsKey(name);
    }

    /** Stores {@code value} under {@code name}, replacing what was there — Unreal's {@code Set}. */
    public void set(String name, Object value) {
        if (value == null) {
            objects.remove(name);
        } else {
            objects.put(name, value);
        }
    }

    /** Forgets what is under {@code name} — Unreal's {@code Invalidate(FName)}. */
    public void invalidate(String name) {
        objects.remove(name);
    }

    /** Forgets everything the {@code reason} reaches — for both reasons, all of it, as Unreal's. */
    public void invalidate(InvalidationReason reason) {
        objects.clear();
    }

    /** Unreal's {@code InvalidateAll}. */
    public void invalidateAll() {
        invalidate(InvalidationReason.FULL_RESET);
    }
}

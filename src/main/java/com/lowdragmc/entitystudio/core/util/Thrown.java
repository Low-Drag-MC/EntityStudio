package com.lowdragmc.entitystudio.core.util;

import org.jetbrains.annotations.Nullable;

/**
 * <b>The first of several throws, handed on once all are tried</b> — for a loop asked for directly that tries each of
 * its own whatever another throws, as Unreal's loops call each (a Blueprint's error stays in its own), and answers its
 * caller with what went wrong: the first, the later ones kept under it.
 */
public final class Thrown {

    private Thrown() {
    }

    /** What was caught so far, {@code next} added: the first, the later ones kept under it — but never itself. */
    public static Throwable first(@Nullable Throwable first, Throwable next) {
        if (first == null) {
            return next;
        }
        if (next != first) {
            first.addSuppressed(next);
        }
        return first;
    }

    /**
     * Throws what {@link #first} kept, if anything, as it is — an exception, an {@link Error}, or a checked one code it
     * called threw sneakily (Kotlin, a sneaky throw), which would otherwise be lost here.
     */
    public static void handOn(@Nullable Throwable first) {
        if (first != null) {
            throw Thrown.<RuntimeException>sneaky(first);
        }
    }

    @SuppressWarnings("unchecked")
    private static <E extends Throwable> E sneaky(Throwable thrown) throws E {
        throw (E) thrown;
    }
}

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

    /**
     * What was caught so far, {@code next} added: the first, the later ones kept under it — but never itself. ⚠️ An
     * {@link Error} nobody should catch (a stack overflow, out of memory — anything but a {@link LinkageError}, which a
     * mod's missing class is) leads whenever it came: kept under a plain exception, a caller that takes exceptions would
     * take it too.
     */
    public static Throwable first(@Nullable Throwable first, Throwable next) {
        if (first == null) {
            return next;
        }
        if (next == first) {
            return first;
        }
        if (grave(next) && !grave(first)) {
            next.addSuppressed(first);
            return next;
        }
        first.addSuppressed(next);
        return first;
    }

    private static boolean grave(Throwable thrown) {
        return thrown instanceof Error && !(thrown instanceof LinkageError);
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

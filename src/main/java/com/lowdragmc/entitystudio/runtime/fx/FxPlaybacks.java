package com.lowdragmc.entitystudio.runtime.fx;

import org.jetbrains.annotations.Nullable;

/**
 * Where the side's {@link FxPlayback} is kept: the client installs one at client setup, a
 * dedicated server never does. Common code asks {@link #current()} and treats null as "nothing
 * here draws" — the same shape as {@code ClientNotifies.deliversHere}, for the same reason.
 */
public final class FxPlaybacks {

    @Nullable
    private static volatile FxPlayback current;

    private FxPlaybacks() {
    }

    @Nullable
    public static FxPlayback current() {
        return current;
    }

    public static void install(@Nullable FxPlayback playback) {
        current = playback;
    }
}

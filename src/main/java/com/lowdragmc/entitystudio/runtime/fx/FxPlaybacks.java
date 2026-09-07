package com.lowdragmc.entitystudio.runtime.fx;

import org.jetbrains.annotations.Nullable;

/**
 * Where the side's {@link FxPlayback} is kept: the client installs one at client setup, a
 * dedicated server never does. Common code asks {@link #current()} and treats null as "nothing
 * here draws".
 *
 * <p>⚠️ <b>This is process-wide, and {@code ClientNotifies.deliversHere} is per delivery</b> — they
 * are not the same shape and must not be read as one. In a single-player world the client installs
 * a playback that the integrated server's scripts then find, because there is one JVM and one
 * static field. That is exactly why {@code ClientFxPlayback} asks the <i>tree</i> which side it is
 * on before it touches Photon: the answer this class gives is "somebody here draws", not "you do".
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

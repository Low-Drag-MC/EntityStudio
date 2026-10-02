package com.lowdragmc.entitystudio.runtime.audio;

import org.jetbrains.annotations.Nullable;

/**
 * Where the side's {@link SoundPlayback} is kept: the client installs one at client setup, a dedicated server never
 * does. ⚠️ Process-wide, as {@code FxPlaybacks} is: in a single-player world the integrated server finds the client's,
 * so whoever plays asks first whether its copy is a drawn one.
 */
public final class SoundPlaybacks {

    @Nullable
    private static volatile SoundPlayback current;

    private SoundPlaybacks() {
    }

    @Nullable
    public static SoundPlayback current() {
        return current;
    }

    public static void install(@Nullable SoundPlayback playback) {
        current = playback;
    }
}

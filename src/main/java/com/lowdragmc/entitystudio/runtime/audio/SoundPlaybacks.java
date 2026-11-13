package com.lowdragmc.entitystudio.runtime.audio;

import org.jetbrains.annotations.Nullable;

/**
 * Where the side's {@link SoundPlayback} is kept: the client installs one at client setup, a dedicated server never
 * does. Process-wide, as {@code FxPlaybacks} is: in single player the integrated server finds the client's, so
 * {@code ClientSoundPlayback} checks which side the tree is on before it plays anything.
 */
public final class SoundPlaybacks {

    @Nullable
    private static volatile SoundPlayback current;

    private SoundPlaybacks() {}

    @Nullable
    public static SoundPlayback current() {
        return current;
    }

    public static void install(@Nullable SoundPlayback playback) {
        current = playback;
    }
}

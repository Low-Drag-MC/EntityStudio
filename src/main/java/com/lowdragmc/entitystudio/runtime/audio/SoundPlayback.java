package com.lowdragmc.entitystudio.runtime.audio;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What a side that hears offers common code about sounds</b> — playing one at a body, at a bone of it, or at a place,
 * once or until stopped. Installed by the client ({@link SoundPlaybacks#install}); absent on a dedicated server,
 * where {@link SoundPlaybacks#current()} is null and nothing plays — the arrangement {@code FxPlaybacks} has for FX.
 */
public interface SoundPlayback {

    /**
     * Plays a registered sound.
     *
     * @param body    the body it belongs to — what it follows, and whose world it plays in
     * @param sound   the sound event's id, {@code namespace:path}
     * @param volume  how loud
     * @param pitch   how high
     * @param bone    a bone of the body to play at; empty for the body itself
     * @param at      a place to play at instead of the body; null for none
     * @param follow  move with the body (or the bone) while it plays
     * @param looping play it again each time it ends, until stopped
     * @return the sound; null when this side plays nothing, the sound is not registered or the body is in no world
     */
    @Nullable
    SoundHandle play(
            ESObject body,
            String sound,
            float volume,
            float pitch,
            String bone,
            @Nullable Vec3 at,
            boolean follow,
            boolean looping);

    /** A sound that is playing. */
    interface SoundHandle {

        /** Whether it is still playing. */
        boolean isPlaying();

        /**
         * Stops it — Unreal's {@code FadeOut}.
         *
         * @param fadeSeconds how long it takes to fall to {@code fadeVolume}; 0 stops it at once
         * @param fadeVolume  the volume, of its own, it fades to before it stops
         */
        void stop(float fadeSeconds, float fadeVolume);
    }
}

package com.lowdragmc.entitystudio.runtime.audio;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * What a side that hears offers common code about sounds: playing one at a body, at a bone of it, or at a place, once
 * or until stopped. Installed by the client ({@link SoundPlaybacks#install}); absent on a dedicated server, where
 * {@link SoundPlaybacks#current()} is null and nothing plays. The same arrangement as {@code FxPlaybacks}.
 */
public interface SoundPlayback {

    /**
     * Plays a registered sound.
     *
     * @param body     the body it belongs to — what it follows, and whose world it plays in
     * @param sound    the sound event's id, {@code namespace:path}
     * @param category the volume slider it answers to in the player's sound options
     * @param volume   how loud
     * @param pitch    how high
     * @param bone     a bone of the body to play at; empty for the body itself
     * @param at       a place to play at instead of the body; null for none
     * @param follow   move with the body (or the bone) while it plays
     * @param looping  play it again each time it ends, until stopped
     * @return the sound; null when this side plays nothing, the sound is not registered, the body is in no world or the
     *     player turned {@code category} all the way down
     */
    @Nullable
    SoundHandle play(
            ESObject body,
            String sound,
            SoundSource category,
            float volume,
            float pitch,
            String bone,
            @Nullable Vec3 at,
            boolean follow,
            boolean looping);

    /**
     * {@link #play(ESObject, String, SoundSource, float, float, String, Vec3, boolean, boolean)} on an entity that
     * carries no prefab — a vanilla mob a cue plays on: at the middle of it, as a body with no bone named plays. Null as
     * there, and on a side that offers none.
     */
    @Nullable
    default SoundHandle play(
            Entity entity,
            String sound,
            SoundSource category,
            float volume,
            float pitch,
            @Nullable Vec3 at,
            boolean follow,
            boolean looping) {
        return null;
    }

    /** Plays a sound once, flat, at the listener: an Inspector's Play button, hearing what was picked. */
    void preview(SoundEvent sound, float volume, float pitch);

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

        /**
         * How loud it plays from the next tick on, a fade going on under it. A sound started louder than 1 is heard
         * farther off, and keeps the reach it started with.
         */
        void setVolume(float volume);

        /** How high it plays from the next tick on. Minecraft plays 0.5 to 2 and holds anything else to that. */
        void setPitch(float pitch);

        /** Moves it, for one played at a place rather than following its body. */
        void setPosition(double x, double y, double z);
    }
}

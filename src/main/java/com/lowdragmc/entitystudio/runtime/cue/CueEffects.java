package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.runtime.audio.SoundPlayback;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What one moment of a cue plays</b> — Unreal's {@code FGameplayCueNotify_BurstEffects} /
 * {@code FGameplayCueNotify_LoopingEffects} ({@code GameplayCueNotifyTypes.h}): its FX and its sounds.
 *
 * @param particles the FX
 * @param sounds    the sounds
 */
public record CueEffects(List<CueParticle> particles, List<CueSound> sounds) {

    public static final CueEffects NONE = new CueEffects(null, null);

    public CueEffects {
        List<CueParticle> fx = new ArrayList<>();
        if (particles != null) {
            for (CueParticle particle : particles) {
                if (particle != null && !particle.isEmpty()) {
                    fx.add(particle);
                }
            }
        }
        particles = List.copyOf(fx);
        List<CueSound> heard = new ArrayList<>();
        if (sounds != null) {
            for (CueSound sound : sounds) {
                if (sound != null && !sound.isEmpty()) {
                    heard.add(sound);
                }
            }
        }
        sounds = List.copyOf(heard);
    }

    /** Just FX. */
    public static CueEffects of(List<CueParticle> particles) {
        return new CueEffects(particles, null);
    }

    public boolean isEmpty() {
        return particles.isEmpty() && sounds.isEmpty();
    }

    /** Plays all of it once — Unreal's {@code ExecuteEffects}. */
    public void burst(ESObject target, GameplayCueParameters parameters) {
        for (CueParticle particle : particles) {
            particle.play(target, parameters);
        }
        for (CueSound sound : sounds) {
            sound.play(target, parameters, false);
        }
    }

    /** Starts all of it for as long as it is let run — Unreal's {@code StartEffects}. */
    public Running start(ESObject target, GameplayCueParameters parameters) {
        List<FxHandle> fx = new ArrayList<>(particles.size());
        for (CueParticle particle : particles) {
            FxHandle handle = particle.play(target, parameters);
            if (handle != null) {
                fx.add(handle);
            }
        }
        List<Running.Heard> heard = new ArrayList<>(sounds.size());
        for (CueSound sound : sounds) {
            SoundPlayback.SoundHandle handle = sound.play(target, parameters, true);
            if (handle != null) {
                heard.add(new Running.Heard(sound, handle));
            }
        }
        return new Running(fx, heard);
    }

    /** What {@link #start} has running — Unreal's {@code FGameplayCueNotify_SpawnResult} for a loop. */
    public record Running(List<FxHandle> fx, List<Heard> sounds) {

        public static final Running NONE = new Running(List.of(), List.of());

        record Heard(CueSound sound, SoundPlayback.SoundHandle handle) {}

        /** Whether any of it still plays. */
        public boolean isAlive() {
            for (FxHandle handle : fx) {
                if (handle.isAlive()) {
                    return true;
                }
            }
            for (Heard heard : sounds) {
                if (heard.handle().isPlaying()) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Stops it — Unreal's {@code StopEffects}: FX let drain (or dropped, when {@code force}), sounds faded as each
         * says.
         */
        public void stop(boolean force) {
            for (FxHandle handle : fx) {
                handle.stop(force);
            }
            for (Heard heard : sounds) {
                heard.handle()
                        .stop(
                                force ? 0f : heard.sound().loopingFadeOutDuration(),
                                heard.sound().loopingFadeVolumeLevel());
            }
        }
    }

    /** The one with nothing in it, for a null. */
    public static CueEffects orNone(@Nullable CueEffects effects) {
        return effects == null ? NONE : effects;
    }
}

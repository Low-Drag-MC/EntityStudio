package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * A component the preview transport bar can drive. Clip playback is scrubbable; graph
 * playback is not (state machines have no random access — Unreal's Persona only scrubs
 * plain sequences too), so the bar disables its slider and readout for such targets.
 */
public interface ITransportTarget {

    void play();

    void pause();

    void stop();

    boolean isPlaying();

    /** Whether {@link #seek} / the scrub slider are meaningful for this target. */
    boolean isScrubbable();

    /** Total duration in seconds, or 0 when unknown / not scrubbable. */
    float duration();

    /** Current playback time in seconds (display only when not scrubbable). */
    float time();

    /** Scrub to a time; no-op when {@link #isScrubbable()} is false. */
    void seek(float time);

    /** What the bar shows on the right: clip name, graph name, … */
    String displayLabel();
}

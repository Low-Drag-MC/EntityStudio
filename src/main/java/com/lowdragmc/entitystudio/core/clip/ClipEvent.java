package com.lowdragmc.entitystudio.core.clip;

/**
 * A time marker on a clip. Clips only emit semantic ids — what an event means
 * (sound, particle, attack window) is decided by whoever subscribes (P3+).
 *
 * @param time seconds from clip start, in {@code [0, duration]}
 * @param id   semantic identifier, e.g. {@code "footstep"}
 * @param args free-form argument string (structured args are a later format extension)
 */
public record ClipEvent(float time, String id, String args) {
}

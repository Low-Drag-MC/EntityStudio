package com.lowdragmc.entitystudio.runtime.input;

/**
 * What a trigger may know beyond its own value.
 *
 * <p>Unreal hands triggers the whole {@code UEnhancedPlayerInput}; this hands them only what the built-in ones read,
 * leaving a third-party trigger fewer ways to be non-deterministic.
 *
 * <p>Nothing here reads the world. A trigger runs only on the machine with the keyboard, but the request it produces
 * is reproduced on the server and on every replayed tick, so a world-reading trigger would decide something the
 * server cannot reproduce. The same contract as {@code InputProducerComponent}, one layer down.
 */
public interface TriggerContext {

    /**
     * What another action has reached, by id — what a chord reads.
     *
     * <p>Evaluation order is not guaranteed: if the chorded action has not been evaluated yet, this answers with its
     * previous state. Unreal does the same, which is why a chord reacts a frame late; sorting the evaluation would
     * only move the problem to cycles.
     */
    TriggerState stateOf(String actionId);

    /**
     * Seconds since this runtime started, monotonic. For repeated taps, which need to know how long ago the previous
     * tap was with nothing held in between. Supplied, not read from a system clock, so a test can drive it.
     */
    float now();

    /**
     * How many times the source of this value went down since the previous evaluation.
     *
     * <p>Not derivable from the value: a key pressed and released between two evaluations looks untouched. The count
     * comes from the key callbacks, and stops "press" and "double tap" losing fast taps.
     *
     * <p>Zero for anything without edges: an analogue axis reports only its level.
     */
    int presses();

    /** How many times it came up since the previous evaluation. A tap needs both. */
    int releases();
}

package com.lowdragmc.entitystudio.runtime.input;

/**
 * What a trigger is allowed to know beyond its own value.
 *
 * <p>Unreal hands triggers the whole {@code UEnhancedPlayerInput}; this hands them two facts,
 * because those are the two anything built in actually reads and a narrower surface is a shorter
 * list of things a third-party trigger can make non-deterministic.
 *
 * <p>⚠️ <b>Nothing here reads the world.</b> A trigger runs only on the machine with the keyboard,
 * so a trigger that consulted the world would decide something the server cannot reproduce — and the
 * request the trigger produces <i>is</i> reproduced, on the server and again on every replayed tick.
 * That is the same contract {@code InputProducerComponent} states, one layer down.
 */
public interface TriggerContext {

    /**
     * What another action reached this tick — what a chord reads.
     *
     * <p>By id rather than by object because {@code core} may not name a
     * {@code ResourceLocation}; the asset layer resolves the reference and the id is what survives.
     *
     * <p>⚠️ <b>Order matters and is not guaranteed.</b> The chorded action may not have been
     * evaluated yet this tick, in which case this answers with <i>last</i> tick's state — which is
     * exactly what Unreal does, and why a chord is documented as reacting a frame late. Sorting the
     * evaluation would only move the problem to a cycle.
     */
    TriggerState stateOf(String actionId);

    /**
     * Seconds since this runtime started, monotonic.
     *
     * <p>For the one trigger that needs an absolute clock rather than an accumulated duration —
     * repeated taps, which have to know how long ago the previous tap was even though nothing was
     * held in between. Supplied rather than read from a system clock so a test can drive it.
     */
    float now();

    /**
     * How many times the source of this value went down <b>during</b> the tick.
     *
     * <p>⚠️ <b>Not derivable from the value, and that is the point.</b> This runtime evaluates at
     * 20 Hz — one sample per simulation tick, because the request that comes out of it is per tick —
     * so a key pressed and released inside 50 ms has the same level at both ends of the tick as one
     * that was never touched. 50 ms is well within a human tap. The count comes from the key
     * callback, which fires per frame, and it is what stops "press" and "double tap" losing fast
     * input.
     *
     * <p>Zero for anything without an edge to count — an analogue axis reports its level and nothing
     * else, which is correct: a stick has no presses.
     */
    int presses();

    /** …and up. The other half of the same fact; a tap needs both. */
    int releases();
}

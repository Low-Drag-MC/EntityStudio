package com.lowdragmc.entitystudio.runtime.fx;

/**
 * <b>One playing FX, as both sides may speak of it.</b>
 *
 * <p>The client's {@code PhotonFxInstance} is the only implementation, and it wraps a Photon runtime that
 * a dedicated server never has. Scripts and components that live on both sides hold this instead:
 * on a client it is the real thing, on a server nothing ever hands one out ({@link FxPlayback} is
 * absent there) and every node that would ask for one answers null. What the interface offers is
 * exactly what Photon offers a running FX and nothing invented over it — see {@code PhotonFxInstance}.
 */
public interface FxHandle {

    /** Whether the runtime exists and has not ended — finished, destroyed, or discarded by its engine. */
    boolean isAlive();

    /** Stops it: {@code force} drops what is visible at once, otherwise what is in the air drains. */
    void stop(boolean force);

    /** Drops what is playing and emits the FX again from its start. */
    void restart();

    /**
     * How fast it plays: 1 normal, 0.5 half speed, 0 frozen. Scales both the particles and the FX's
     * own timeline ({@code FXRuntime.setRate}); above 1 it costs the extra simulated time and
     * nothing else.
     *
     * <p>Write-only, deliberately: nothing asks a handle how fast it is going — a notify knows what
     * it asked for and a script has its own number — so a getter here would be an interface method
     * with no caller and two test doubles to implement. What the FX <b>actually</b> holds is a
     * different question, and {@code PhotonFxInstance.appliedRate} is where a test asks it.
     */
    void setPlayRate(float rate);

    /**
     * Overrides one of the FX's runtime slots: {@code object} is an object's name in the FX editor,
     * {@code path} the same dotted key its timeline uses ({@code "physics.friction"}). False when
     * there is no such object or slot.
     */
    boolean set(String object, String path, Object value);

    /** Hands the slot back to its authored value. */
    boolean clear(String object, String path);
}

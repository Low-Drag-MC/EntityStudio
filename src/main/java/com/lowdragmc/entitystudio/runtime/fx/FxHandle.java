package com.lowdragmc.entitystudio.runtime.fx;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.lowdraglib2.math.HDRColor;

/**
 * One playing FX, in a type both sides can load. The only implementation is the client's {@code PhotonFxInstance},
 * over a Photon runtime a dedicated server never has; scripts and components that run on both sides hold this
 * instead. On a server nothing hands one out ({@link FxPlayback} is absent) and every node that would ask for one
 * answers null. It offers what Photon offers a running FX and nothing invented over it.
 *
 * <p>Not an asset: it lives as long as its particles, and a variable cannot save it.
 */
@ScriptClass(category = "es_fx")
public interface FxHandle {

    /** Whether the runtime exists and has not ended — finished, destroyed, or discarded by its engine. */
    @ScriptCallable(name = "isFXAlive", pure = true)
    boolean isAlive();

    /**
     * Stops it.
     *
     * @param force drop what is visible at once, rather than let what is in the air drain
     */
    @ScriptCallable(name = "stopFXInstance")
    void stop(boolean force);

    /** Drops what is playing and emits the FX again from its start. */
    @ScriptCallable(name = "restartFXInstance")
    void restart();

    /**
     * How fast it plays: 1 normal, 0.5 half speed, 0 frozen. Scales both the particles and the FX's
     * own timeline; above 1 it costs the extra simulated time and nothing else.
     *
     * @param rate 1 normal, 0.5 half speed, 0 frozen — 1 until set
     * @implNote {@code FXRuntime.setRate}; the pin's 1 is Unreal's C++ default, and 1 until set is where Niagara's
     *           {@code SetCustomTimeDilation} starts. Write-only on purpose: a notify knows
     * what it asked for and a script has its own number, so a getter would have no caller.
     */
    @ScriptCallable(name = "setFXPlayRate")
    void setPlayRate(@ScriptPin(defaultValue = "1") float rate);

    /**
     * Overrides one of the FX's runtime slots: {@code object} is an object's name in the FX editor,
     * {@code path} the same dotted key its timeline uses ({@code "physics.friction"}). False when
     * there is no such object or slot.
     */
    boolean set(String object, String path, Object value);

    /**
     * Writes a number into one of the FX's runtime slots; false when there is no such object or slot.
     *
     * @param object an object's name in the FX editor
     * @param path   the slot's key, the dotted one the FX timeline uses ({@code physics.friction})
     * @param value  the number
     * @return false when there is no such object or slot
     * @implNote Unreal's {@code Set Float Parameter}.
     */
    @ScriptCallable(name = "setFXFloat")
    default boolean setFloat(String object, String path, float value) {
        return object != null && path != null && set(object, path, value);
    }

    /**
     * Writes a colour into one of the FX's colour slots; false when there is no such object or colour slot. Past 1 goes
     * in as an HDR colour's intensity.
     *
     * @param object an object's name in the FX editor
     * @param path   the colour slot's key, the dotted one the FX timeline uses
     * @param value  the colour
     * @return false when there is no such object or colour slot
     * @implNote Unreal's {@code Set Color Parameter} ({@code UFXSystemComponent::SetColorParameter}, Niagara's
     *           {@code Set Variable (LinearColor)}).
     */
    @ScriptCallable(name = "setFXColor")
    default boolean setColor(String object, String path, HDRColor value) {
        // a drive, intensity as the fifth channel: the only path a colour slot accepts — set() would store the wrong
        // type in it
        return object != null
                && path != null
                && value != null
                && drive(
                        object,
                        "config." + path,
                        new float[] {value.getR(), value.getG(), value.getB(), value.getA(), value.getIntensity()},
                        5);
    }

    /**
     * Drives one whole property of one object from sampled channel values: what an FX notify's property animation
     * writes every tick (doc 27 §10).
     *
     * <p>{@code property} is Photon's own property identity: {@code "transform.position"}, {@code "transform.rotation"}
     * (degrees), {@code "transform.scale"}, or {@code "config." + slot path} for a runtime slot. Photon's
     * {@code AnimatedPropertyType} does the typed write, so nothing here guesses at boxing. Unlike {@link #set}, which
     * takes an already-typed value, this hands raw channels to the property that knows what they mean.
     *
     * @param values   the channels, in the first {@code channels} cells; the cells past them may hold anything (a
     *                 caller sampling several properties shares one scratch array)
     * @param channels how many of {@code values} are this property's, which must be all it has (a colour takes four,
     *                 or five with an HDR intensity): a drive that no longer matches the FX it names is skipped, not
     *                 half-applied
     * @return false when the FX has no such object, no such property, or one of another width
     */
    boolean drive(String object, String property, float[] values, int channels);

    /** Hands the slot back to its authored value. */
    boolean clear(String object, String path);
}

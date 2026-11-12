package com.lowdragmc.entitystudio.runtime.fx;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.lowdraglib2.math.HDRColor;

/**
 * <b>One playing FX, as both sides may speak of it.</b>
 *
 * <p>The client's {@code PhotonFxInstance} is the only implementation, and it wraps a Photon runtime that
 * a dedicated server never has. Scripts and components that live on both sides hold this instead:
 * on a client it is the real thing, on a server nothing ever hands one out ({@link FxPlayback} is
 * absent there) and every node that would ask for one answers null. What the interface offers is
 * exactly what Photon offers a running FX and nothing invented over it — see {@code PhotonFxInstance}.
 *
 * <p>A playback is not an asset: it lives as long as its particles and is not a thing a variable can save.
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
     * @param rate 1 normal, 0.5 half speed, 0 frozen — 1 until set, as Niagara's {@code SetCustomTimeDilation}
     *             starts
     * @implNote {@code FXRuntime.setRate}. The pin's 1 is Unreal's C++ default ({@code NiagaraComponent.h:335}).
     * Write-only, deliberately: nothing asks a handle how fast it is going — a notify knows what it asked for and a
     * script has its own number — so a getter here would be an interface method with no caller and two test doubles
     * to implement. What the FX <b>actually</b> holds is a different question, and
     * {@code PhotonFxInstance.appliedRate} is where a test asks it.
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
     * Writes a number into one of the FX's runtime slots — Unreal's {@code Set Float Parameter}; false when there is
     * no such object or slot.
     *
     * @param object an object's name in the FX editor
     * @param path   the slot's key, the dotted one the FX timeline uses ({@code physics.friction})
     * @param value  the number
     * @return false when there is no such object or slot
     */
    @ScriptCallable(name = "setFXFloat")
    default boolean setFloat(String object, String path, float value) {
        return object != null && path != null && set(object, path, value);
    }

    /**
     * Writes a colour into one of the FX's colour slots — Unreal's {@code Set Color Parameter}
     * ({@code UFXSystemComponent::SetColorParameter}, Niagara's {@code Set Variable (LinearColor)}); false when there
     * is no such object or colour slot. Past 1 goes in as an HDR colour's intensity.
     *
     * @param object an object's name in the FX editor
     * @param path   the colour slot's key, the dotted one the FX timeline uses
     * @param value  the colour
     * @return false when there is no such object or colour slot
     */
    @ScriptCallable(name = "setFXColor")
    default boolean setColor(String object, String path, HDRColor value) {
        // as a property drive with the intensity as a fifth channel — the one door a colour slot is written through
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
     * <b>Drives one whole property of one object from sampled channel values</b> — what an FX
     * notify's property animation writes every tick (doc 27 §10).
     *
     * <p>{@code property} is Photon's own property identity: {@code "transform.position"},
     * {@code "transform.rotation"} (degrees), {@code "transform.scale"}, or {@code "config." + slot
     * path} for a runtime slot. The typed write is Photon's ({@code AnimatedPropertyType.apply}), so
     * a numeric slot, a three-channel one and a transform are all reached the same way and none of
     * the boxing is guessed at here.
     *
     * <p>Unlike {@link #set}, which takes the caller's own already-typed value, this hands raw
     * channel numbers to the property that knows what they mean.
     *
     * @param values   the channels, in the first {@code channels} cells; a caller sampling several
     *                 properties into one scratch array leaves whatever it likes past them
     * @param channels how many of {@code values} are this property's — which must be all the property
     *                 has, or nothing is written: a drive whose channels no longer match the FX it
     *                 names is skipped, not half-applied
     * @return false when the FX has no such object, no such property, or one of another width
     */
    boolean drive(String object, String property, float[] values, int channels);

    /** Hands the slot back to its authored value. */
    boolean clear(String object, String path);
}

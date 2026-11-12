package com.lowdragmc.entitystudio.runtime.input.modifiers;

import com.lowdragmc.entitystudio.runtime.input.InputModifier;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Bends the value by an exponent, sign preserved — Unreal's
 * {@code UInputModifierResponseCurveExponential}.
 *
 * <p>An exponent above 1 gives fine control near the centre and speed at the edge, which is what
 * aiming with a stick wants. Exactly 1 is the identity, and it is the default so that adding this
 * and not configuring it changes nothing.
 */
public final class ResponseCurveModifier extends InputModifier {

    public static final String ID = "es:response_curve";

    @Configurable(name = "es.input.curve_x", tips = "es.input.curve_x.tip")
    @ConfigNumber(
            range = {0.01, 10},
            wheel = 0.05)
    public float x = 1f;

    @Configurable(name = "es.input.curve_y", tips = "es.input.curve_y.tip")
    @ConfigNumber(
            range = {0.01, 10},
            wheel = 0.05)
    public float y = 1f;

    @Configurable(name = "es.input.curve_z", tips = "es.input.curve_z.tip")
    @ConfigNumber(
            range = {0.01, 10},
            wheel = 0.05)
    public float z = 1f;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public InputValue modify(InputValue value, float deltaSeconds) {
        return value.withComponents(curve(value.x(), x), curve(value.y(), y), curve(value.z(), z));
    }

    /** Sign out, magnitude bent, sign back. Raising a negative to a fractional power is NaN. */
    private static float curve(float component, float exponent) {
        if (exponent == 1f) {
            return component;
        }
        return Math.signum(component) * (float) Math.pow(Math.abs(component), exponent);
    }

    @Override
    public InputModifier copy() {
        ResponseCurveModifier copy = new ResponseCurveModifier();
        copy.x = x;
        copy.y = y;
        copy.z = z;
        return copy;
    }
}

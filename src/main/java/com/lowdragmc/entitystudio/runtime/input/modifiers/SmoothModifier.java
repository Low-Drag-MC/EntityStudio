package com.lowdragmc.entitystudio.runtime.input.modifiers;

import com.lowdragmc.entitystudio.runtime.input.InputModifier;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Eases the value towards its target instead of snapping — Unreal's
 * {@code UInputModifierSmoothDelta} with the lerp method.
 *
 * <p>What makes a keyboard feel like a stick: W produces 0 or 1 with nothing in between, and a
 * locomotion blend space driven straight off that pops between idle and run. Smoothing it here
 * rather than in the blend space is the right place because it is a property of <i>this input on
 * this device</i>, not of the animation.
 *
 * <p><b>Holds state</b>, which is allowed and is why {@link #copy()} does not carry it: a fresh
 * binding starts from where the input is, not from where some other binding was.
 */
public final class SmoothModifier extends InputModifier {

    public static final String ID = "es:smooth";

    /**
     * How fast it chases, per second. Zero jumps straight to the target.
     *
     * <p>Frame-rate independent: the step is {@code 1 - exp(-speed·dt)} rather than {@code speed·dt},
     * so the same number feels the same at any tick length. The naive form is the one everybody
     * writes first and it makes the smoothing depend on the tick rate — which here would mean the
     * client and a differently-configured server disagreeing about what was asked for.
     */
    @Configurable(name = "es.input.smooth_speed", tips = "es.input.smooth_speed.tip")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.5)
    public float speed = 10f;

    private float x;
    private float y;
    private float z;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public InputValue modify(InputValue value, float deltaSeconds) {
        if (speed <= 0f || deltaSeconds <= 0f) {
            x = value.x();
            y = value.y();
            z = value.z();
            return value;
        }
        float alpha = 1f - (float) Math.exp(-speed * deltaSeconds);
        x += (value.x() - x) * alpha;
        y += (value.y() - y) * alpha;
        z += (value.z() - z) * alpha;
        return value.withComponents(x, y, z);
    }

    @Override
    public void reset() {
        x = 0f;
        y = 0f;
        z = 0f;
    }

    @Override
    public InputModifier copy() {
        SmoothModifier copy = new SmoothModifier();
        copy.speed = speed;
        return copy;
    }
}

package com.lowdragmc.entitystudio.runtime.input.modifiers;

import com.lowdragmc.entitystudio.runtime.input.InputModifier;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Eases the value towards its target instead of snapping — Unreal's {@code UInputModifierSmoothDelta} with the lerp
 * method.
 *
 * <p>Makes a keyboard feel like a stick: W gives 0 or 1, and a locomotion blend space driven straight off that pops
 * between idle and run. Smoothed here rather than in the blend space because it is a property of this input on this
 * device, not of the animation.
 *
 * <p>Holds state, which {@link #copy()} does not carry: a fresh binding starts from where the input is, not from where
 * another binding was.
 */
public final class SmoothModifier extends InputModifier {

    public static final String ID = "es:smooth";

    /**
     * How fast it chases, per second. Zero jumps straight to the target.
     *
     * <p>The step is {@code 1 - exp(-speed·dt)}, not {@code speed·dt}, so the same number feels the same at any frame
     * rate.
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

package com.lowdragmc.entitystudio.runtime.input.modifiers;

import com.lowdragmc.entitystudio.runtime.input.InputModifier;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Ignores small input and rescales the rest — Unreal's {@code UInputModifierDeadZone}.
 *
 * <p>Values between {@link #lower} and {@link #upper} are remapped onto 0..1, so the first
 * perceptible movement of a stick produces the smallest non-zero value rather than a jump to 0.2.
 *
 * <p>{@link Shape#RADIAL} is Epic's default and the right one for a stick: applying the dead zone to
 * each axis separately chamfers the corners, so a stick pushed exactly diagonally reads shorter than
 * one pushed along an axis.
 */
public final class DeadZoneModifier extends InputModifier {

    public static final String ID = "es:dead_zone";

    public enum Shape {
        /** Per axis. Matches the old UE4 behaviour; corners come out chamfered. */
        AXIAL,
        /** All axes together, smoothed — the default. */
        RADIAL,
        /** All axes together, no smoothing: below the floor is nothing, above it is unscaled. */
        UNSCALED_RADIAL
    }

    @Configurable(name = "es.input.dead_zone_lower", tips = "es.input.dead_zone_lower.tip")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.01)
    public float lower = 0.2f;

    @Configurable(name = "es.input.dead_zone_upper", tips = "es.input.dead_zone_upper.tip")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.01)
    public float upper = 1f;

    @Configurable(name = "es.input.dead_zone_shape", tips = "es.input.dead_zone_shape.tip")
    public Shape shape = Shape.RADIAL;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public InputValue modify(InputValue value, float deltaSeconds) {
        return switch (shape) {
            case AXIAL -> value.withComponents(remap(value.x()), remap(value.y()), remap(value.z()));
            case RADIAL -> {
                float magnitude = value.magnitude();
                if (magnitude <= 0f) {
                    yield value;
                }
                float scale = remap(magnitude) / magnitude;
                yield value.withComponents(value.x() * scale, value.y() * scale, value.z() * scale);
            }
            case UNSCALED_RADIAL -> {
                float magnitude = value.magnitude();
                if (magnitude < lower) {
                    yield value.withComponents(0f, 0f, 0f);
                }
                if (magnitude > upper && magnitude > 0f) {
                    float scale = upper / magnitude;
                    yield value.withComponents(value.x() * scale, value.y() * scale, value.z() * scale);
                }
                yield value;
            }
        };
    }

    /** |v| below the floor is nothing; between floor and ceiling is 0..1; above is 1. Sign kept. */
    private float remap(float component) {
        float magnitude = Math.abs(component);
        float span = Math.max(1e-6f, upper - lower);
        float scaled = Math.min(1f, Math.max(0f, (magnitude - lower) / span));
        return Math.signum(component) * scaled;
    }

    @Override
    public InputModifier copy() {
        DeadZoneModifier copy = new DeadZoneModifier();
        copy.lower = lower;
        copy.upper = upper;
        copy.shape = shape;
        return copy;
    }
}

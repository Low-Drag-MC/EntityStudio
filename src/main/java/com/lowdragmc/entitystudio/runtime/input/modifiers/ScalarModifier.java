package com.lowdragmc.entitystudio.runtime.input.modifiers;

import com.lowdragmc.entitystudio.runtime.input.InputModifier;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/** Multiplies each axis by a constant — Unreal's {@code UInputModifierScalar}. Sensitivity. */
public final class ScalarModifier extends InputModifier {

    public static final String ID = "es:scalar";

    @Configurable(name = "es.input.scale_x", tips = "es.input.scale_x.tip")
    @ConfigNumber(
            range = {-100, 100},
            wheel = 0.1)
    public float x = 1f;

    @Configurable(name = "es.input.scale_y", tips = "es.input.scale_y.tip")
    @ConfigNumber(
            range = {-100, 100},
            wheel = 0.1)
    public float y = 1f;

    @Configurable(name = "es.input.scale_z", tips = "es.input.scale_z.tip")
    @ConfigNumber(
            range = {-100, 100},
            wheel = 0.1)
    public float z = 1f;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public InputValue modify(InputValue value, float deltaSeconds) {
        return value.withComponents(value.x() * x, value.y() * y, value.z() * z);
    }

    @Override
    public InputModifier copy() {
        ScalarModifier copy = new ScalarModifier();
        copy.x = x;
        copy.y = y;
        copy.z = z;
        return copy;
    }
}

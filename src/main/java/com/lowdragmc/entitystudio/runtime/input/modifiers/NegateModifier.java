package com.lowdragmc.entitystudio.runtime.input.modifiers;

import com.lowdragmc.entitystudio.runtime.input.InputModifier;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Flips the sign of the chosen axes — Unreal's {@code UInputModifierNegate}. Why one action serves both W and S: two
 * mappings to it, one negated.
 *
 * <p>All three by default, as Unreal's. Every key source here gives one number, on X, so flipping all three negates a
 * key whether the Negate comes before a Swizzle or after it; X alone does nothing after one.
 */
public final class NegateModifier extends InputModifier {

    public static final String ID = "es:negate";

    @Configurable(name = "es.input.negate_x", tips = "es.input.negate_x.tip")
    public boolean x = true;

    @Configurable(name = "es.input.negate_y", tips = "es.input.negate_y.tip")
    public boolean y = true;

    @Configurable(name = "es.input.negate_z", tips = "es.input.negate_z.tip")
    public boolean z = true;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public InputValue modify(InputValue value, float deltaSeconds) {
        return value.withComponents(x ? -value.x() : value.x(), y ? -value.y() : value.y(), z ? -value.z() : value.z());
    }

    @Override
    public InputModifier copy() {
        NegateModifier copy = new NegateModifier();
        copy.x = x;
        copy.y = y;
        copy.z = z;
        return copy;
    }
}

package com.lowdragmc.entitystudio.runtime.input.modifiers;

import com.lowdragmc.entitystudio.runtime.input.InputModifier;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Flips the sign of the chosen axes — Unreal's {@code UInputModifierNegate}.
 *
 * <p>The most-used modifier there is, and it is why one action can serve both W and S: two mappings
 * to the same action, one of them negated. That is how a 1D "move forward" axis is authored without
 * a second action for backwards.
 */
public final class NegateModifier extends InputModifier {

    public static final String ID = "es:negate";

    @Configurable(name = "es.input.negate_x")
    public boolean x = true;
    @Configurable(name = "es.input.negate_y")
    public boolean y = true;
    @Configurable(name = "es.input.negate_z")
    public boolean z = true;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public InputValue modify(InputValue value, float deltaSeconds) {
        return value.withComponents(x ? -value.x() : value.x(),
                y ? -value.y() : value.y(),
                z ? -value.z() : value.z());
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

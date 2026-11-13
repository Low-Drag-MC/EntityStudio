package com.lowdragmc.entitystudio.runtime.input.modifiers;

import com.lowdragmc.entitystudio.runtime.input.InputModifier;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Reorders the components — Unreal's {@code UInputModifierSwizzleAxis}. The other half of WASD as one 2D action:
 * every key's value lands on X, and A and D are swizzled onto Y; otherwise all four would fight over one number.
 */
public final class SwizzleModifier extends InputModifier {

    public static final String ID = "es:swizzle";

    public enum Order {
        /** Swap X and Y — the useful one: puts a 1D key on the Y axis of a 2D action. */
        YXZ,
        ZYX,
        XZY,
        YZX,
        ZXY
    }

    @Configurable(name = "es.input.swizzle_order", tips = "es.input.swizzle_order.tip")
    public Order order = Order.YXZ;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public InputValue modify(InputValue value, float deltaSeconds) {
        float x = value.x();
        float y = value.y();
        float z = value.z();
        return switch (order) {
            case YXZ -> value.withComponents(y, x, z);
            case ZYX -> value.withComponents(z, y, x);
            case XZY -> value.withComponents(x, z, y);
            case YZX -> value.withComponents(y, z, x);
            case ZXY -> value.withComponents(z, x, y);
        };
    }

    @Override
    public InputModifier copy() {
        SwizzleModifier copy = new SwizzleModifier();
        copy.order = order;
        return copy;
    }
}

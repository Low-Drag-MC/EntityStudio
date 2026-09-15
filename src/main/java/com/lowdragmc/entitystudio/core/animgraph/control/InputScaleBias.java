package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * {@code value × scale + bias}, clamped to {@code [0, 1]} — Unreal's {@code FInputScaleBias}
 * ({@code InputScaleBias.cpp:13-16}), the outer of the two modifiers a {@link AlphaInputType#Float}
 * alpha goes through.
 *
 * <p>The clamp is the difference between this and {@link InputScaleBiasClamp}'s own scale and bias:
 * this one always lands in {@code [0, 1]}, because it is the last thing before the alpha is used as
 * a weight; the inner one is a remap and clamps only when asked.
 */
public final class InputScaleBias {

    @Configurable(name = "es.skeletal_control.scale", tips = "es.skeletal_control.scale.tips")
    @ConfigNumber(range = {-10, 10}, wheel = 0.1)
    public float scale = 1f;

    @Configurable(name = "es.skeletal_control.bias", tips = "es.skeletal_control.bias.tips")
    @ConfigNumber(range = {-10, 10}, wheel = 0.1)
    public float bias = 0f;

    public float applyTo(float value) {
        float result = value * scale + bias;
        return result < 0f ? 0f : result > 1f ? 1f : result;
    }

    public void copyInto(InputScaleBias into) {
        into.scale = scale;
        into.bias = bias;
    }
}

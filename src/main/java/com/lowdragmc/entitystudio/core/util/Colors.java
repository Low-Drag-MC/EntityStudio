package com.lowdragmc.entitystudio.core.util;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector4f;
import org.joml.Vector4fc;

/**
 * A colour as an ARGB {@code int} and as four 0..1 floats, and the one way between them: the picker's int, a
 * material's {@code float[4]}, a script pin's colour and a vertex's bytes all go through here, so a colour edited in
 * one and read in another comes back the value it went in as.
 *
 * <p>Floats to a byte are rounded — Unreal's {@code FLinearColor::QuantizeRound}, the one its comments say to use
 * for anything drawn (it matches the GPU's conversion) — and clamped, NaN to 0. A byte to a float is {@code / 255}, Unreal's
 * {@code ReinterpretAsLinear}: Minecraft draws with no linear workflow, so the number a picker shows is the number a
 * shader multiplies by.
 */
public final class Colors {

    private Colors() {}

    /**
     * A linear channel as the display (sRGB) value a shader here multiplies by: what a file that stores colours linear
     * (glTF) means is drawn as that value. Negative and NaN to 0; above 1 follows the same curve, for an HDR colour.
     */
    public static float linearToSrgb(float linear) {
        if (!(linear > 0f)) {
            return 0f;
        }
        return linear <= 0.0031308f ? linear * 12.92f : (float) (1.055 * Math.pow(linear, 1.0 / 2.4) - 0.055);
    }

    /** A 0..1 channel as a byte: rounded, clamped, NaN to 0. */
    public static int channel(float value) {
        return value > 0f ? Math.round(Math.min(value, 1f) * 255f) : 0;
    }

    public static int argb(float r, float g, float b, float a) {
        return channel(a) << 24 | channel(r) << 16 | channel(g) << 8 | channel(b);
    }

    /** red green blue alpha in x y z w. */
    public static int argb(Vector4fc rgba) {
        return argb(rgba.x(), rgba.y(), rgba.z(), rgba.w());
    }

    /** red green blue alpha in x y z w, 0..1. */
    public static Vector4f rgba(int argb) {
        return new Vector4f(
                (argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f, (argb >>> 24) / 255f);
    }

    /** {@code float[]{r, g, b, a}}, 0..1. */
    public static float[] rgbaArray(int argb) {
        return new float[] {
            (argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f, (argb >>> 24) / 255f
        };
    }

    /**
     * A colour written as text, red green blue alpha in x y z w: {@code 0xAARRGGBB}, as a colour's {@code int}
     * default is written; {@code 1, 0.5, 0} or {@code 1, 0.5, 0, 1}, alpha 1 when left out; or Unreal's
     * {@code (R=1,G=0.5,B=0,A=1)}, which a colour copied out of its editor reads. Null for anything else.
     */
    @Nullable
    public static Vector4f parse(String text) {
        String trimmed = text.strip();
        try {
            if (trimmed.startsWith("0x") || trimmed.startsWith("0X")) {
                return rgba((int) Long.parseLong(trimmed.substring(2), 16));
            }
            String body = trimmed.startsWith("(") && trimmed.endsWith(")")
                    ? trimmed.substring(1, trimmed.length() - 1)
                    : trimmed;
            String[] parts = body.split(",");
            if (parts.length < 3 || parts.length > 4) {
                return null;
            }
            float[] channels = {0f, 0f, 0f, 1f};
            for (int i = 0; i < parts.length; i++) {
                String part = parts[i].strip();
                int equals = part.indexOf('=');
                channels[i] = Float.parseFloat(
                        equals < 0 ? part : part.substring(equals + 1).strip());
            }
            return new Vector4f(channels[0], channels[1], channels[2], channels[3]);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}

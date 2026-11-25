package com.lowdragmc.entitystudio.gui.editor.cloth;

/**
 * The colour a painted value is drawn in (doc 72 §5): exactly 0 its own colour in every map — for Max Distance, the
 * points that do not move at all — and the rest along the map between the range's two ends.
 */
final class ClothColours {

    static final int ZERO_MAGENTA = 0xFFFF00FF;
    static final int ZERO_BLUE = 0xFF2E64FF;

    private ClothColours() {}

    static int of(float value, float min, float max, ClothViewOptions.ColourMap map) {
        if (value == 0) {
            return map == ClothViewOptions.ColourMap.WHITE_RED ? ZERO_BLUE : ZERO_MAGENTA;
        }
        float span = max - min;
        float t = span > 1.0e-6f ? Math.clamp((value - min) / span, 0f, 1f) : value >= max ? 1 : 0;
        return switch (map) {
            case GREYSCALE -> grey(t);
            case WHITE_RED -> mix(0xFFEBEBEB, 0xFFE60D0D, t);
            case HEAT -> heat(t);
        };
    }

    private static int grey(float t) {
        // never quite black: a value just above 0 still shows against the dark viewport
        int g = Math.round(24 + t * (255 - 24));
        return 0xFF000000 | g << 16 | g << 8 | g;
    }

    private static int heat(float t) {
        if (t < 0.25f) {
            return mix(0xFF1E3CFF, 0xFF1EC8FF, t / 0.25f);
        }
        if (t < 0.5f) {
            return mix(0xFF1EC8FF, 0xFF3CE03C, (t - 0.25f) / 0.25f);
        }
        if (t < 0.75f) {
            return mix(0xFF3CE03C, 0xFFFFE03C, (t - 0.5f) / 0.25f);
        }
        return mix(0xFFFFE03C, 0xFFF02814, (t - 0.75f) / 0.25f);
    }

    static int mix(int a, int b, float t) {
        int r = Math.round((a >> 16 & 0xFF) + ((b >> 16 & 0xFF) - (a >> 16 & 0xFF)) * t);
        int g = Math.round((a >> 8 & 0xFF) + ((b >> 8 & 0xFF) - (a >> 8 & 0xFF)) * t);
        int bl = Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }

    /** {@code argb} lit by a facing of 0..1: never darker than two thirds, so a cloth seen edge on is still read. */
    static int shade(int argb, float light) {
        float k = 0.66f + 0.34f * Math.clamp(light, 0f, 1f);
        int r = Math.round((argb >> 16 & 0xFF) * k),
                g = Math.round((argb >> 8 & 0xFF) * k),
                b = Math.round((argb & 0xFF) * k);
        return (argb & 0xFF000000) | r << 16 | g << 8 | b;
    }
}

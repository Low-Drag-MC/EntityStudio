package com.lowdragmc.entitystudio.core.util;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

/** The one way between an ARGB int and four floats, and the ways a colour is written down (doc 49). */
class ColorsTest {

    @Test
    void aChannelIsRoundedClampedAndNaNIsZero() {
        assertEquals(128, Colors.channel(0.5f), "rounded, as Unreal's QuantizeRound — 127.5 is 128, not 127");
        assertEquals(255, Colors.channel(3f), "clamped past 1");
        assertEquals(0, Colors.channel(-1f), "and below 0");
        assertEquals(0, Colors.channel(Float.NaN), "NaN is 0, as Unreal's Clamp01NansTo0");
    }

    @Test
    void anIntAndItsFloatsGoBothWaysUnchanged() {
        for (int argb : new int[] {0x80FF8800, 0x00000000, 0xFFFFFFFF, 0x40102030}) {
            assertEquals(argb, Colors.argb(Colors.rgba(argb)), Integer.toHexString(argb));
            Vector4f rgba = Colors.rgba(argb);
            assertArrayEquals(new float[] {rgba.x, rgba.y, rgba.z, rgba.w}, Colors.rgbaArray(argb));
        }
        assertEquals(0x80FF8000, Colors.argb(1f, 0.5f, 0f, 0.5f), "red green blue alpha, alpha in the top byte");
    }

    @Test
    void aColourIsReadFromEveryWayItIsWritten() {
        assertEquals(new Vector4f(1f, 0f, 0f, 1f), Colors.parse("0xFFFF0000"), "a colour int's default");
        assertEquals(new Vector4f(1f, 0.5f, 0f, 1f), Colors.parse("1, 0.5, 0"), "three channels, alpha 1");
        assertEquals(new Vector4f(2f, 0.5f, 0f, 0.25f), Colors.parse(" 2,0.5, 0, 0.25 "), "four, past 1 kept");
        assertEquals(
                new Vector4f(0.25f, 0.5f, 0.75f, 1f), Colors.parse("(R=0.25,G=0.5,B=0.75,A=1)"), "Unreal's own text");
        assertNull(Colors.parse("red"));
        assertNull(Colors.parse("1, 2"));
        assertNull(Colors.parse("0xGG"));
    }

    @Test
    void aLinearValueIsItsDisplayValueOnTheSrgbCurve() {
        assertEquals(0.7354f, Colors.linearToSrgb(0.5f), 1e-4f, "half the light is three quarters on screen");
        assertEquals(0.8356f, Colors.linearToSrgb(0.666f), 1e-4f, "the curve's upper part");
        assertEquals(0.0129f, Colors.linearToSrgb(0.001f), 1e-4f, "and its straight foot, 12.92 times");
        assertEquals(0f, Colors.linearToSrgb(0f));
        assertEquals(1f, Colors.linearToSrgb(1f), 1e-6f);
        assertEquals(0f, Colors.linearToSrgb(-1f), "below 0 is 0");
        assertEquals(0f, Colors.linearToSrgb(Float.NaN), "NaN is 0");
        assertEquals(1.3532f, Colors.linearToSrgb(2f), 1e-4f, "past 1 the same curve, for a glow brighter than white");
    }
}

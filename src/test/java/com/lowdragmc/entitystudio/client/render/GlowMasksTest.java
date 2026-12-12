package com.lowdragmc.entitystudio.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Which texels of a glow map a pack's glowing-eyes program is let draw. */
class GlowMasksTest {

    private static int abgr(int a, int b, int g, int r) {
        return a << 24 | b << 16 | g << 8 | r;
    }

    @Test
    void blackIsClearedAndKeepsItsColour() {
        assertEquals(abgr(0, 0, 0, 0), GlowMasks.masked(abgr(255, 0, 0, 0)));
        assertEquals(abgr(0, 3, 20, 25), GlowMasks.masked(abgr(255, 3, 20, 25)));
    }

    @Test
    void anyChannelAtTheEdgeKeepsTheTexel() {
        // blue is the high byte of the three: a blue glow must not read as dark
        assertEquals(abgr(255, GlowMasks.DARK, 0, 0), GlowMasks.masked(abgr(255, GlowMasks.DARK, 0, 0)));
        assertEquals(abgr(255, 0, GlowMasks.DARK, 0), GlowMasks.masked(abgr(255, 0, GlowMasks.DARK, 0)));
        assertEquals(abgr(255, 0, 0, GlowMasks.DARK), GlowMasks.masked(abgr(255, 0, 0, GlowMasks.DARK)));
    }

    @Test
    void aTexelAlreadyClearStaysClear() {
        assertEquals(abgr(0, 255, 255, 255), GlowMasks.masked(abgr(0, 255, 255, 255)));
        assertEquals(abgr(90, 200, 100, 30), GlowMasks.masked(abgr(90, 200, 100, 30)));
    }
}

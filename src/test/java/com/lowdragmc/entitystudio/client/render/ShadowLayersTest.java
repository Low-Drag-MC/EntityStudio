package com.lowdragmc.entitystudio.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * <b>Which faces a turned body's shadow falls on</b> (doc 43) — vanilla's layers, up the body's up.
 */
class ShadowLayersTest {

    /** ⭐ Standing on a face, the shadow falls on it — on it exactly, and a hair inside it too. */
    @Test
    void theFaceUnderTheFeetIsShaded() {
        assertTrue(ShadowLayers.shades(4.0, 4.0, 0.5f), "on it");
        // ⚠️ a coordinate's last bit left the feet a hair in the wall: flooring alone put them in the
        // layer below and the wall a body stood on never had a shadow on it
        assertTrue(ShadowLayers.shades(4.0 - 1.0E-12, 4.0, 0.5f), "a hair inside it");
        assertTrue(ShadowLayers.shades(-6.0 - 1.0E-12, -6.0, 0.5f), "and below zero, where floor rounds away");
    }

    /** Vanilla's reach: the face of the block the feet are in, down to `reach` under the feet. */
    @Test
    void facesAsFarAsTheReach() {
        assertTrue(ShadowLayers.shades(4.3, 4.0, 0.5f), "the face of the block the feet are in");
        assertTrue(ShadowLayers.shades(4.3, 3.0, 1.5f), "one further down, within reach");
        assertFalse(ShadowLayers.shades(4.3, 3.0, 0.2f), "out of reach");
        assertFalse(ShadowLayers.shades(4.3, 5.0, 0.5f), "and never one above the feet");
    }

    /** It fades with the feet's height above the face, and a hair below counts as none. */
    @Test
    void theHeightItFadesWith() {
        assertEquals(0.3, ShadowLayers.height(4.3, 4.0), 1e-9);
        assertEquals(0.0, ShadowLayers.height(4.0 - 1.0E-12, 4.0), 0.0);
    }
}

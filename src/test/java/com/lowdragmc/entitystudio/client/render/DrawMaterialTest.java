package com.lowdragmc.entitystudio.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import org.junit.jupiter.api.Test;

/**
 * {@link DrawMaterial#discardBelow}: which pixels a mode throws away, against <b>Minecraft's own
 * shaders</b> as the oracle.
 *
 * <p>The numbers below are not chosen, they are read out of
 * {@code assets/minecraft/shaders/core/rendertype_entity_*.fsh} in the client jar: every cutout and
 * every translucent entity shader the game ships opens with {@code if (color.a < 0.1) discard;},
 * and only {@code _solid}, {@code _alpha} and {@code _no_outline} — the opaque ones — keep every
 * pixel. A renderer drawing entities beside vanilla's has no business answering differently.
 */
class DrawMaterialTest {

    /**
     * ⚠️⚠️⚠️ <b>The regression this file exists for.</b> A translucent pixel that is not discarded
     * still writes depth, so the invisible half of a quad punched a hole in everything drawn after
     * it — water, and the shadow under the character's own feet. It reached players because "a mode
     * that does not mask discards nothing" sounds right and is not what the game does, and because
     * most glTF exports say {@code alphaMode: BLEND}: six of the nine sources in the dev library,
     * including all three shipped example characters.
     */
    @Test
    void aBlendingMaterialStillThrowsAwayItsInvisiblePixels() {
        assertEquals(
                DrawMaterial.BLEND_FLOOR,
                DrawMaterial.discardBelow(BlendMode.TRANSLUCENT, 0f),
                "translucent: rendertype_entity_translucent discards below 0.1");
        assertEquals(
                DrawMaterial.BLEND_FLOOR,
                DrawMaterial.discardBelow(BlendMode.ADDITIVE, 0f),
                "additive blends the same way and keeps the same floor");
        // ⚠️ and the material's own cutoff does not lower it: the row belongs to CUTOUT, and a
        // translucent material carrying a stale 0 from an import must not be believed
        assertEquals(DrawMaterial.BLEND_FLOOR, DrawMaterial.discardBelow(BlendMode.TRANSLUCENT, 0.9f));
    }

    @Test
    void anOpaqueMaterialKeepsEveryPixelAndACutoutOneUsesItsOwnNumber() {
        assertEquals(
                0f,
                DrawMaterial.discardBelow(BlendMode.OPAQUE, 0.5f),
                "opaque: rendertype_entity_solid discards nothing, whatever the row says");
        assertEquals(0.5f, DrawMaterial.discardBelow(BlendMode.CUTOUT, 0.5f));
        assertEquals(
                0.25f,
                DrawMaterial.discardBelow(BlendMode.CUTOUT, 0.25f),
                "a cutout material's own number is the whole point of the row");
    }

    /**
     * ⚠️ Every mode answers. A switch that fell through to a default would be a mode added later
     * silently keeping its invisible pixels — which is exactly the shape of the bug above.
     */
    @Test
    void everyBlendModeHasAnAnswer() {
        for (BlendMode mode : BlendMode.values()) {
            float below = DrawMaterial.discardBelow(mode, 0.5f);
            assertEquals(
                    mode == BlendMode.OPAQUE, below == 0f, mode + " keeps every pixel only if it is the opaque mode");
        }
    }
}

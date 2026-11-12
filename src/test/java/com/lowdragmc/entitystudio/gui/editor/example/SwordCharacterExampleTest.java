package com.lowdragmc.entitystudio.gui.editor.example;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The set the example ships with, and what a set refuses to be. */
class SwordCharacterExampleTest {

    @Test
    void theSetItShipsWithHasEveryOptionalPieceThisFileHas() {
        SwordSet set = SwordSet.HF_MAN;
        assertTrue(set.hasJump(), "the drawn jump up and down");
        assertTrue(set.hasHeavy());
        assertTrue(set.hasFinisher(), "the finisher out of the first light stage");
        assertEquals(4, set.lightCombo().size());
        assertEquals("Torso", set.upperBodyRoot(), "the draw and the sheathe play under the torso");
        // measured off the file: the windows sit before the hits, and every stage has both
        for (int i = 0; i < set.lightCombo().size() - 1; i++) {
            assertTrue(set.comboWindows().get(i) > 0f, "stage " + (i + 1) + " has a window");
        }
        assertTrue(
                set.finisherWindow() >= set.comboWindows().get(0),
                "the finisher matches the first stage later than the next light stage does");
    }

    @Test
    void aSetWithoutALightAttackOrWithMismatchedTimingsIsRefused() {
        SwordSet base = SwordSet.HF_MAN;
        assertThrows(
                IllegalArgumentException.class,
                () -> new SwordSet(
                        base.bodyMesh(),
                        base.upperBodyRoot(),
                        base.bladeJoint(),
                        base.sheathedIdle(),
                        base.sheathedWalk(),
                        base.armedIdle(),
                        base.armedWalk(),
                        base.armedRun(),
                        base.draw(),
                        base.sheathe(),
                        base.jumpUp(),
                        base.jumpDown(),
                        java.util.List.of(),
                        java.util.List.of(),
                        java.util.List.of(),
                        base.heavy(),
                        base.heavyHit(),
                        base.finisher(),
                        base.finisherWindow(),
                        base.finisherHit(),
                        base.dodgeForward(),
                        base.dodgeBack(),
                        base.pelvisBone(),
                        base.legs(),
                        base.walkStrideSpeed()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new SwordSet(
                        base.bodyMesh(),
                        base.upperBodyRoot(),
                        base.bladeJoint(),
                        base.sheathedIdle(),
                        base.sheathedWalk(),
                        base.armedIdle(),
                        base.armedWalk(),
                        base.armedRun(),
                        base.draw(),
                        base.sheathe(),
                        base.jumpUp(),
                        base.jumpDown(),
                        base.lightCombo(),
                        java.util.List.of(0.3f),
                        base.lightHits(),
                        base.heavy(),
                        base.heavyHit(),
                        base.finisher(),
                        base.finisherWindow(),
                        base.finisherHit(),
                        base.dodgeForward(),
                        base.dodgeBack(),
                        base.pelvisBone(),
                        base.legs(),
                        base.walkStrideSpeed()));
    }
}

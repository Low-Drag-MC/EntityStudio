package com.lowdragmc.entitystudio.gui.editor.blendspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The blend space editor's document against the asset it opens and saves. */
class BlendSpaceDocumentTest {

    private static BlendSpace directional() {
        return new BlendSpace(
                "Locomotion",
                new BlendSpace.Axis(
                        "Speed",
                        0f,
                        600f,
                        6,
                        true,
                        false,
                        BlendSpace.Smoothing.of(0.3f, BlendSpace.SmoothingType.EASE_IN_OUT)),
                new BlendSpace.Axis(
                        "Direction",
                        -180f,
                        180f,
                        8,
                        false,
                        true,
                        new BlendSpace.Smoothing(0.4f, BlendSpace.SmoothingType.SPRING_DAMPER, 0.7f, 120f)),
                List.of(new BlendSpace.Sample("back", 600f, -180f), new BlendSpace.Sample("back", 600f, 180f)));
    }

    /** Opening and saving without touching anything must not lose a single axis setting. */
    @Test
    void everyAxisSettingSurvivesOpeningAndSaving() {
        BlendSpace original = directional();
        BlendSpace saved = BlendSpaceDocument.fromAsset(original).toAsset();
        assertEquals(original.axisX(), saved.axisX());
        assertEquals(original.axisY(), saved.axisY());
        assertEquals(original.sampleCount(), saved.sampleCount());
    }

    /** The editor's undo keeps a copy and restores it: a 1D space's vertical axis included, the samples new objects. */
    @Test
    void aCopyRestoresWhatWasEdited() {
        BlendSpaceDocument document = BlendSpaceDocument.fromAsset(directional());
        document.setTwoDimensional(false);
        BlendSpaceDocument before = document.copy();
        assertTrue(before.sameAs(document));
        BlendSpaceDocument.Sample moved = document.samples().getFirst();
        moved.x = 300f;
        document.axisY().setMaxSpeed(5f);
        document.addSample("idle", 0f, 0f);
        assertFalse(before.sameAs(document));
        document.restore(before);
        assertTrue(before.sameAs(document));
        assertEquals(2, document.samples().size());
        assertEquals(600f, document.samples().getFirst().x, 0f);
        assertEquals(120f, document.axisY().maxSpeed(), 0f);
        assertFalse(document.samples().contains(moved));
    }

    @Test
    void editsReachTheSavedAsset() {
        BlendSpaceDocument document = BlendSpaceDocument.fromAsset(directional());
        document.axisX().setWrapInput(true);
        document.axisX().setSmoothingType(BlendSpace.SmoothingType.CUBIC);
        document.axisY().setMaxSpeed(45f);
        BlendSpace saved = document.toAsset();
        assertTrue(saved.axisX().wrapInput());
        assertEquals(BlendSpace.SmoothingType.CUBIC, saved.axisX().smoothing().type());
        assertEquals(45f, saved.axisY().smoothing().maxSpeed(), 0f);
    }

    /** The panel shows what will be saved: Unreal's ClampMin 0 is held as the value is typed. */
    @Test
    void theSmoothingNumbersCannotGoNegative() {
        BlendSpaceDocument.Axis axis =
                BlendSpaceDocument.fromAsset(directional()).axisY();
        axis.setSmoothingTime(-1f);
        axis.setDampingRatio(-0.5f);
        axis.setMaxSpeed(-90f);
        assertEquals(0f, axis.smoothingTime(), 0f);
        assertEquals(0f, axis.dampingRatio(), 0f);
        assertEquals(0f, axis.maxSpeed(), 0f);
        assertFalse(axis.smoothing().isEnabled());
    }

    /** Switching to 1D and back restores the vertical axis as it was, wrap and smoothing included. */
    @Test
    void aSpaceTurnedOneDimensionalKeepsItsVerticalAxisForLater() {
        BlendSpace original = directional();
        BlendSpaceDocument document = BlendSpaceDocument.fromAsset(original);
        document.setTwoDimensional(false);
        assertNull(document.toAsset().axisY());
        document.setTwoDimensional(true);
        assertEquals(original.axisY(), document.toAsset().axisY());
    }
}

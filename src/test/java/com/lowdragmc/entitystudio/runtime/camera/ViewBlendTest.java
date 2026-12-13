package com.lowdragmc.entitystudio.runtime.camera;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * A view blended between two: position, facing, bars, angle and focus, each as its kind blends. Numbers only; that a
 * client's frame is drawn from them is {@code es_sequence}'s and {@code es_camera}'s to say.
 */
class ViewBlendTest {

    private static final float WINDOW = 16f / 9f;

    private static ViewBlend ends() {
        ViewBlend blend = new ViewBlend();
        blend.from.position.set(0, 10, 0);
        blend.from.rotation.identity();
        blend.from.fov = 0f;
        blend.from.aspect = 0f;
        blend.to.position.set(4, 10, 8);
        blend.to.rotation.set(new Quaternionf().rotateY((float) Math.toRadians(90)));
        blend.to.fov = 30f;
        blend.to.aspect = 2f;
        return blend;
    }

    @Test
    void withNothingToBlendFromItIsItsOtherEnd() {
        ViewBlend blend = ends().blend(false, 0.25f, WINDOW);
        assertFalse(blend.isBlended());
        assertEquals(1f, blend.weight());
        assertEquals(4.0, blend.position.x, 1e-9);
        assertEquals(8f / 9f, blend.pictureHeight, 1e-6f);
        assertEquals(CameraView.windowFov(30f, 8f / 9f), blend.windowFov(70f), 1e-4f);
        assertEquals(30f, blend.filmFov(70f), 1e-6f);
    }

    @Test
    void partOfTheWayItIsBetweenItsEnds() {
        ViewBlend blend = ends().blend(true, 0.25f, WINDOW);
        assertTrue(blend.isBlended());
        assertEquals(1.0, blend.position.x, 1e-9);
        assertEquals(2.0, blend.position.z, 1e-9);
        Vector3f forward = blend.rotation.transform(new Vector3f(0, 0, -1));
        // a quarter of a quarter turn
        assertEquals(Math.toRadians(22.5), Math.atan2(-forward.x, -forward.z), 1e-4);
        // the bars a quarter in: from none to a ninth of the height
        assertEquals(1f - 0.25f / 9f, blend.pictureHeight, 1e-6f);
        assertEquals(1f, blend.pictureWidth, 1e-6f);
    }

    /** A turn and a tilt at once blend as each, so the view never rolls on the way; and each takes the short way. */
    @Test
    void itTurnsAndTiltsEachTheShortWayWithoutRolling() {
        ViewBlend blend = ends();
        CameraView.lensRotation(0f, -45f, 0f, blend.from.rotation);
        CameraView.lensRotation(135f, 20f, 0f, blend.to.rotation);
        Vector3f angles = CameraView.lensAngles(blend.blend(true, 0.5f, WINDOW).rotation, new Vector3f());
        assertEquals(67.5f, angles.x, 1e-3f);
        assertEquals(-12.5f, angles.y, 1e-3f);
        assertEquals(0f, angles.z, 1e-3f, "no roll in between");

        CameraView.lensRotation(170f, 0f, 0f, blend.from.rotation);
        CameraView.lensRotation(-170f, 0f, 10f, blend.to.rotation);
        CameraView.lensAngles(blend.blend(true, 0.25f, WINDOW).rotation, angles);
        assertEquals(175f, angles.x, 1e-3f, "across the back, not the long way round");
        assertEquals(2.5f, angles.z, 1e-3f);
    }

    /** From a view looking straight down or up, only the pitch moves: no roll, no swing of the yaw. */
    @Test
    void fromStraightDownOrUpItOnlyTips() {
        for (float pole : new float[] {90f, -90f}) {
            ViewBlend blend = ends();
            CameraView.lensRotation(120f, pole, 0f, blend.from.rotation);
            CameraView.lensRotation(120f, pole / 9f, 0f, blend.to.rotation);
            for (float w : new float[] {0.25f, 0.5f}) {
                Vector3f angles = CameraView.lensAngles(blend.blend(true, w, WINDOW).rotation, new Vector3f());
                assertEquals(120f, angles.x, 1e-2f, "the yaw at " + pole + ", " + w);
                assertEquals(pole + (pole / 9f - pole) * w, angles.y, 1e-2f);
                assertEquals(0f, angles.z, 1e-2f, "the roll at " + pole + ", " + w);
            }
        }
    }

    /** On a body's frame (walking a wall), the angles are the body's: the same blend, turned with it. */
    @Test
    void onABodysFrameTheAnglesAreReadAgainstIt() {
        Quaternionf frame = new Quaternionf().rotateZ((float) Math.toRadians(90));
        ViewBlend blend = ends();
        blend.from.rotation.set(frame).mul(CameraView.lensRotation(0f, -45f, 0f, new Quaternionf()));
        blend.to.rotation.set(frame).mul(CameraView.lensRotation(135f, 20f, 0f, new Quaternionf()));
        Vector3f angles = CameraView.lensAngles(blend.blend(true, 0.5f, WINDOW, frame).rotation, frame, new Vector3f());
        assertEquals(67.5f, angles.x, 1e-3f);
        assertEquals(-12.5f, angles.y, 1e-3f);
        assertEquals(0f, angles.z, 1e-3f);
    }

    @Test
    void anEndThatNamesNoAngleHasThePlayersAndEachIsWidenedForItsOwnBars() {
        ViewBlend blend = ends().blend(true, 0.5f, WINDOW);
        float film = CameraView.windowFov(30f, 8f / 9f);
        assertEquals((70f + film) / 2f, blend.windowFov(70f), 1e-4f);
        assertEquals(50f, blend.filmFov(70f), 1e-4f);
    }

    @Test
    void aBlurComesInFromNothingAtTheFocusOfTheEndThatHasOne() {
        ViewBlend blend = ends();
        blend.to.aperture = 2f;
        blend.to.focusDistance = 6f;
        blend.to.sensorHeight = 24f;
        blend.blend(true, 0.25f, WINDOW);
        assertEquals(2f, blend.aperture, 1e-6f, "the lens is the one that has an aperture, not half of it");
        assertEquals(6f, blend.focusDistance, 1e-6f);
        assertEquals(0.25f, blend.blur(), 1e-6f, "and a quarter of its blur shows");
        assertEquals(24f, blend.sensorHeight(), 1e-6f);
        // the other way: out to a view with no aperture
        ViewBlend out = new ViewBlend();
        out.from.aperture = 2f;
        out.from.focusDistance = 6f;
        out.blend(true, 0.25f, WINDOW);
        assertEquals(0.75f, out.blur(), 1e-6f);
        assertEquals(6f, out.focusDistance, 1e-6f);
    }

    @Test
    void twoLensesBlendTheirFocusAndAnUnfocusedViewHasNoBlur() {
        ViewBlend blend = ends();
        blend.from.aperture = 4f;
        blend.from.focusDistance = 2f;
        blend.to.aperture = 2f;
        blend.to.focusDistance = 6f;
        blend.blend(true, 0.5f, WINDOW);
        assertEquals(3f, blend.aperture, 1e-6f);
        assertEquals(4f, blend.focusDistance, 1e-6f);
        assertEquals(1f, blend.blur(), 1e-6f);
        assertEquals(0f, ends().blend(true, 0.5f, WINDOW).blur());
        assertEquals(0f, ends().blend(false, 1f, WINDOW).blur());
    }

    @Test
    void aLongerOrWiderOpenLensBlursMore() {
        // 35 mm on a 14 mm film is about 22.6 degrees; focused at 3 blocks, at f/1.4
        float long35 = CameraView.blurAtInfinity(3f, 1.4f, 14f, 22.62f);
        assertEquals(0.035 * 0.035 / (1.4 * (3 - 0.035)) / 0.014 / 2, long35, 2e-4);
        assertTrue(CameraView.blurAtInfinity(3f, 1.4f, 14f, 60f) < long35, "a wider angle is a shorter lens");
        assertTrue(CameraView.blurAtInfinity(3f, 8f, 14f, 22.62f) < long35 / 5f, "stopped down");
        assertTrue(CameraView.blurAtInfinity(30f, 1.4f, 14f, 22.62f) < long35 / 9f, "focused far off");
        assertEquals(0f, CameraView.blurAtInfinity(3f, 0f, 14f, 22.62f), "no aperture, no blur");
    }
}

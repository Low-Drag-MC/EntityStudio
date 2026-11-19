package com.lowdragmc.entitystudio.runtime.camera;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * A shake is a function of how far into it the view is, and nothing else; and the film a camera is given decides its
 * angle and its bars by plain trigonometry. Both are checked as numbers here; that a client's view really moves by
 * them is {@code es_sequence}'s to say.
 */
class CameraShakeTest {

    private static final CameraShake SHAKE = CameraShake.builder()
            .duration(1f)
            .blend(0.2f, 0.4f)
            .frequency(10f)
            .position(0.5f, 0.25f, 0.1f)
            .rotation(4f, 3f, 2f)
            .fov(5f)
            .build();

    private static ViewOffset at(CameraShake shake, float time, float scale) {
        ViewOffset offset = new ViewOffset();
        shake.sample(time, scale, offset);
        return offset;
    }

    @Test
    void aMomentOfAShakeIsTheSameEveryTimeItIsAsked() {
        ViewOffset once = at(SHAKE, 0.37f, 1f);
        ViewOffset again = at(SHAKE, 0.37f, 1f);
        assertFalse(once.isNothing(), "the shake moves the view at all");
        assertEquals(once.position, again.position);
        assertEquals(once.rotation, again.rotation);
        assertEquals(once.fov, again.fov);
    }

    @Test
    void itIsNothingBeforeItBeginsAndAfterItEnds() {
        assertTrue(at(SHAKE, -0.1f, 1f).isNothing());
        assertTrue(at(SHAKE, 1.01f, 1f).isNothing());
        assertEquals(0f, SHAKE.envelope(0f), 1e-6f, "it comes in from nothing");
        assertEquals(0f, SHAKE.envelope(1f), 1e-6f, "and dies away to nothing");
    }

    @Test
    void itComesInAndDiesAwayOverItsBlends() {
        assertEquals(0.5f, SHAKE.envelope(0.1f), 1e-6f);
        assertEquals(1f, SHAKE.envelope(0.4f), 1e-6f);
        assertEquals(0.5f, SHAKE.envelope(0.8f), 1e-6f);
    }

    @Test
    void itNeverThrowsTheViewFurtherThanItsAmplitudes() {
        for (CameraShake.Pattern pattern : CameraShake.Pattern.values()) {
            CameraShake shake = CameraShake.builder()
                    .duration(4f)
                    .blend(0f, 0f)
                    .frequency(7f)
                    .pattern(pattern)
                    .position(0.5f, 0.25f, 0.1f)
                    .fov(5f)
                    .build();
            float furthest = 0f;
            for (float time = 0f; time < 4f; time += 0.013f) {
                ViewOffset offset = at(shake, time, 1f);
                Vector3f moved = offset.position;
                assertTrue(Math.abs(moved.x) <= 0.5f + 1e-4f, pattern + " right " + moved.x);
                assertTrue(Math.abs(moved.y) <= 0.25f + 1e-4f, pattern + " up " + moved.y);
                assertTrue(Math.abs(moved.z) <= 0.1f + 1e-4f, pattern + " forward " + moved.z);
                assertTrue(Math.abs(offset.fov) <= 5f + 1e-4f, pattern + " fov " + offset.fov);
                furthest = Math.max(furthest, Math.abs(moved.x));
            }
            assertTrue(furthest > 0.3f, pattern + " reaches most of its amplitude: " + furthest);
        }
    }

    @Test
    void theScaleIsHowHard() {
        ViewOffset whole = at(SHAKE, 0.5f, 1f);
        ViewOffset half = at(SHAKE, 0.5f, 0.5f);
        assertTrue(Math.abs(whole.position.x) > 1e-3f, "shaken at all at this moment, or half of it says nothing");
        assertEquals(whole.position.x * 0.5f, half.position.x, 1e-6f);
        assertEquals(whole.fov * 0.5f, half.fov, 1e-6f);
        assertTrue(at(SHAKE, 0.5f, 0f).isNothing());
    }

    @Test
    void aShakeSavedReadsBackTheSame() {
        assertEquals(SHAKE, CameraShake.read(SHAKE.write()));
        CameraShake wave = CameraShake.builder()
                .pattern(CameraShake.Pattern.WAVE)
                .rotation(0f, 0f, 3f)
                .build();
        assertEquals(wave, CameraShake.read(wave.write()));
    }

    @Test
    void aShakeFallsOffWithDistance() {
        assertEquals(1f, CameraShakes.falloff(3f, 4f, 12f));
        assertEquals(0.5f, CameraShakes.falloff(8f, 4f, 12f), 1e-6f);
        assertEquals(0f, CameraShakes.falloff(12f, 4f, 12f));
        assertEquals(0f, CameraShakes.falloff(40f, 4f, 12f));
    }

    @Test
    void aFocalLengthIsAnAngleUpTheFilm() {
        CameraComponent camera = new CameraComponent();
        camera.fov = 55f;
        assertEquals(55f, camera.lensFov(), "with no focal length the angle is the camera's own");
        camera.focalLength = 7f;
        camera.sensorHeight = 14f;
        assertEquals(90f, camera.lensFov(), 1e-3f, "half the film's height away: a right angle");
        camera.focalLength = 35f;
        assertEquals(22.62f, camera.lensFov(), 0.01f);
    }

    @Test
    void aConstrainedPictureKeepsItsShapeAndItsAngle() {
        CameraComponent camera = new CameraComponent();
        assertEquals(0f, camera.filmAspect(), "not constrained: whatever the window is");
        camera.constrainAspectRatio = true;
        camera.sensorWidth = 28f;
        camera.sensorHeight = 14f;
        assertEquals(2f, camera.filmAspect(), 1e-6f);
        // a 2:1 film in a 16:9 window: bars above and below
        float window = 16f / 9f;
        assertEquals(1f, CameraView.pictureWidth(2f, window));
        float height = CameraView.pictureHeight(2f, window);
        assertEquals(8f / 9f, height, 1e-6f);
        // and in a 3:1 window: bars at the sides
        assertEquals(1f, CameraView.pictureHeight(2f, 3f));
        assertEquals(2f / 3f, CameraView.pictureWidth(2f, 3f), 1e-6f);
        // the window sees more than the film: the part between the bars is the film's own angle
        float windowFov = CameraView.windowFov(60f, height);
        double between = 2.0 * Math.toDegrees(Math.atan(Math.tan(Math.toRadians(windowFov) / 2.0) * height));
        assertEquals(60.0, between, 1e-3);
        assertEquals(60f, CameraView.windowFov(60f, 1f), "no bars, no widening");
    }
}

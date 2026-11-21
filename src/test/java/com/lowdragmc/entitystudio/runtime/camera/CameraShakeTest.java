package com.lowdragmc.entitystudio.runtime.camera;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * A shake as a function of time alone, and a camera's film and lens trigonometry, checked as numbers. That a client's
 * view really moves by them is {@code es_sequence}'s to say.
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

    // Values over the shake's length. Photon's functions cannot be made without a game, so these are worked out by a
    // stand-in that knows two shapes: a line from one number to another, and a range picked by chance. That Photon's
    // own are read and worked out on a client is es_sequence's to say.

    private static ShakeValue line(float from, float to) {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("from", from);
        tag.putFloat("to", to);
        return ShakeValue.function(tag);
    }

    private static ShakeValue range(float low, float high) {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("low", low);
        tag.putFloat("high", high);
        return ShakeValue.function(tag);
    }

    private static void workedOut(Runnable test) {
        ShakeValue.install((function, progress, chance) -> function.contains("from")
                ? function.getFloat("from") + (function.getFloat("to") - function.getFloat("from")) * progress
                : function.getFloat("low") + (function.getFloat("high") - function.getFloat("low")) * chance);
        try {
            test.run();
        } finally {
            ShakeValue.install(null);
        }
    }

    /** One swing a second, sideways alone, at full strength from start to end. */
    private static CameraShake.Builder swing() {
        return CameraShake.builder().duration(2f).blend(0f, 0f).frequency(1f).pattern(CameraShake.Pattern.WAVE);
    }

    @Test
    void aValueDrawnOverTheShakeIsReadWhereTheShakeHasGot() {
        workedOut(() -> {
            CameraShake shake = swing().position(line(0f, 1f), ShakeValue.ZERO, ShakeValue.ZERO)
                    .build();
            // a quarter of a second into each swing the wave is at its top, so what is read is the amount alone
            assertEquals(0.125f, at(shake, 0.25f, 1f).position.x, 1e-4f, "an eighth of the way through");
            assertEquals(0.625f, at(shake, 1.25f, 1f).position.x, 1e-4f, "five eighths");
            assertEquals(0f, at(shake, 0.25f, 1f).position.y, "what is not shaken stays");
        });
    }

    @Test
    void aRandomRangeIsPickedOnceForAPlayingAndAgainForTheNext() {
        workedOut(() -> {
            CameraShake shake = swing().position(range(1f, 3f), ShakeValue.ZERO, ShakeValue.ZERO)
                    .build();
            Set<Float> picked = new HashSet<>();
            for (int seed = 1; seed <= 20; seed++) {
                ViewOffset early = new ViewOffset();
                shake.sample(0.25f, 1f, seed, early);
                ViewOffset late = new ViewOffset();
                shake.sample(1.25f, 1f, seed, late);
                assertEquals(early.position.x, late.position.x, 1e-4f, "the same all through playing " + seed);
                assertTrue(early.position.x >= 1f && early.position.x <= 3f, "within the range: " + early.position.x);
                picked.add(early.position.x);
            }
            assertTrue(picked.size() > 10, "⭐ another playing picks again: " + picked);
        });
    }

    /**
     * The cycles gone by are the frequency summed so far. Taken as the time times the frequency now, a shake that
     * slows would run its waves backwards: at a second and a half, twenty a second slowing to none over two seconds
     * has swung 18.75 times, not 7.5.
     */
    @Test
    void aFrequencyThatSlowsStillRunsItsWavesForward() {
        workedOut(() -> {
            CameraShake shake =
                    swing().frequency(line(20f, 0f)).position(1f, 0f, 0f).build();
            for (float time : new float[] {0.1f, 0.5f, 1f, 1.5f, 1.93f}) {
                double cycles = 20.0 * time - 5.0 * time * time;
                assertEquals(
                        Math.sin(cycles * Math.PI * 2.0), at(shake, time, 1f).position.x, 2e-2, "at " + time + " s");
            }
            assertEquals(-1f, at(shake, 1.5f, 1f).position.x, 2e-2f, "⭐ 18.75 swings in, not 7.5");
        });
    }

    @Test
    void aShakeWithNoLengthOfItsOwnHasEachValueAsItStarts() {
        workedOut(() -> {
            CameraShake held = swing().duration(0f)
                    .position(line(0.3f, 1f), ShakeValue.ZERO, ShakeValue.ZERO)
                    .build();
            assertEquals(0.3f, at(held, 0.25f, 1f).position.x, 1e-4f);
            assertEquals(0.3f, at(held, 7.25f, 1f).position.x, 1e-4f, "however long it is held");
            // and given a length (a section's), it is drawn over that
            assertEquals(0.3f + 0.7f * 0.125f, at(held.lasting(2f), 0.25f, 1f).position.x, 1e-4f);
        });
    }

    @Test
    void withNobodyToWorkItOutAFunctionComesToNothing() {
        CameraShake shake =
                swing().position(line(1f, 1f), ShakeValue.ZERO, ShakeValue.ZERO).build();
        assertTrue(at(shake, 0.25f, 1f).isNothing(), "a server has no Photon to ask");
        assertEquals(0f, line(1f, 1f).at(0.5f, 0f));
        assertEquals(2f, ShakeValue.of(2f).at(0.5f, 0f), "a plain number asks nobody");
    }

    @Test
    void aValueIsSavedAsThePlainNumberItIsOrAsItsFunction() {
        CameraShake shake = swing().frequency(line(20f, 5f))
                .position(ShakeValue.of(0.5f), range(0f, 1f), ShakeValue.ZERO)
                .build();
        CompoundTag saved = shake.write();
        assertTrue(saved.contains("right", Tag.TAG_FLOAT), "a number as shakes always saved it");
        assertEquals(0.5f, saved.getFloat("right"));
        assertTrue(saved.contains("up", Tag.TAG_COMPOUND), "a function as Photon saved it");
        assertEquals(shake, CameraShake.read(saved));
        // the saved function is the value's own: changing what was handed in or out changes neither
        CompoundTag mine = new CompoundTag();
        mine.putFloat("from", 1f);
        ShakeValue value = ShakeValue.function(mine);
        mine.putFloat("from", 9f);
        assertEquals(1f, value.function().getFloat("from"));
        assertEquals(0f, ShakeValue.function(mine).constant(), "a function has no number beside it");
        assertEquals(0f, ShakeValue.of(Float.NaN).constant(), "and a number is a number");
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

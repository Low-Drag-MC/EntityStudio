package com.lowdragmc.entitystudio.runtime.camera;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The one piece of the camera layer that is arithmetic, tested without a window.</b>
 *
 * <p>Everything else about the camera is "did the two vanilla events change what got drawn", which
 * needs a client and lives in {@code CameraScenario}. This is the part that can be wrong on its own:
 * how far the camera moves toward the body in a given amount of time.
 */
class CameraLagTest {

    private static CameraComponent lagging(float speed) {
        CameraComponent camera = new CameraComponent();
        camera.rotationLagSpeed = speed;
        return camera;
    }

    /**
     * Zero is instant — Unreal's convention, and what makes a fresh component behave like vanilla.
     *
     * <p>⚠️ If this were "very slow" rather than "off", every prefab that added a camera to change
     * the third-person distance would also, silently, acquire a camera that never quite points where
     * the player is looking.
     */
    @Test
    void zeroSpeedIsInstant() {
        CameraComponent camera = lagging(0f);
        // ⚠️ Placed FIRST, and that is the whole difference between this test and a green one that
        // asserts nothing. The first call always jumps — see the test below — so a version that
        // called followTowards once was exercising that path and would have passed just as happily
        // against a zero speed that froze the camera instead of tracking it. Found by a mutation
        // (`<= 0f` → `< 0f`) surviving: the second gate hid the one under test.
        camera.followTowards(0f, 0f, 1f / 60f);

        camera.followTowards(90f, 30f, 1f / 60f);
        assertEquals(90f, camera.yaw(), 1e-4f);
        assertEquals(30f, camera.pitch(), 1e-4f);
    }

    /**
     * ⚠️ The first frame jumps, however much lag is configured.
     *
     * <p>"Catch up with the body" and "have never been anywhere" are the same state in the fields
     * alone, so without this a lagging camera would spend its first seconds swinging round from
     * zero — most visibly on the frame a prefab is mounted.
     */
    @Test
    void theFirstFrameJumpsRatherThanEasingInFromNowhere() {
        CameraComponent camera = lagging(1f);
        camera.followTowards(90f, 0f, 1f / 60f);
        assertEquals(90f, camera.yaw(), 1e-4f, "the first frame has no previous angle to ease from");

        camera.followTowards(180f, 0f, 1f / 60f);
        assertTrue(camera.yaw() < 100f,
                "and every frame after it eases, got " + camera.yaw());
    }

    /**
     * ⭐⭐ <b>How far it gets in one second does not depend on the frame rate.</b>
     *
     * <p>This is the property the whole {@code speed × dt} form exists for, and the one a plausible
     * mistake breaks: a fixed per-frame fraction — {@code lerp(current, target, 0.1f)} — reads
     * perfectly well and makes a 240 fps client's camera four times stiffer than a 60 fps one, which
     * presents as "the camera feels different on my machine" and is untraceable from a screenshot.
     *
     * <p>Both runs cover one second and must land on {@code 1 − e^(−1) ≈ 63.2%} of the way.
     */
    @Test
    void catchUpIsPerSecondNotPerFrame() {
        float travelled60 = travelAfterOneSecond(60);
        float travelled240 = travelAfterOneSecond(240);

        assertEquals(63.2f, travelled60, 1.5f, "60 fps should cover 1 - e^-1 of the gap");
        assertEquals(63.2f, travelled240, 1.5f, "and 240 fps the same");
        assertTrue(Math.abs(travelled60 - travelled240) < 1f,
                "the two frame rates disagree by " + Math.abs(travelled60 - travelled240)
                        + " degrees over one second");
    }

    /** One second of chasing a target 100° away, at {@code fps} frames per second. */
    private static float travelAfterOneSecond(int fps) {
        CameraComponent camera = lagging(1f);
        camera.followTowards(0f, 0f, 1f / fps);   // place it
        for (int i = 0; i < fps; i++) {
            camera.followTowards(100f, 0f, 1f / fps);
        }
        return camera.yaw();
    }

    /**
     * ⚠️⚠️ <b>The yaw eases the short way round.</b>
     *
     * <p>179° to −179° is two degrees apart. A straight {@code lerp} travels the other 358°, so the
     * camera whips almost a full turn — and only when the player happens to be facing roughly south,
     * which is why this is the kind of thing that ships.
     */
    @Test
    void theYawTakesTheShortWayRound() {
        CameraComponent camera = lagging(1f);
        camera.followTowards(179f, 0f, 1f / 60f);   // place it

        camera.followTowards(-179f, 0f, 0.5f);      // alpha = 0.5, so halfway
        float yaw = camera.yaw();
        assertTrue(Math.abs(Math.abs(yaw) - 180f) < 1f,
                "halfway from 179 to -179 is +-180, not 0 — got " + yaw);
    }

    /**
     * ⚠️ <b>The limit is on the angle, not on how fast it may change.</b>
     *
     * <p>{@code Entity.turn} multiplies what it is handed by 0.15 and adds it, so clamping the
     * <i>ask</i> would cap the turn <b>rate</b> — the view would still reach straight up, just
     * slowly, and the number in the inspector would mean nothing like what it says.
     *
     * <p>⚠️ A first version of this test did the arithmetic itself and asserted on its own result,
     * which is a green test of nothing: mutating the real method could not have reddened it. It
     * calls {@link CameraComponent#allowedPitchDelta} now, which is why that method exists at this
     * shape at all.
     */
    @Test
    void thePitchLimitCapsTheAngleAndNotTheRate() {
        CameraComponent camera = new CameraComponent();
        camera.pitchMax = 30f;

        // 400 * 0.15 = 60 degrees of travel, from 0, against a limit of 30
        float allowance = camera.allowedPitchDelta(0f, 400f);

        assertEquals(200f, allowance, 1e-3f, "the allowance that lands exactly on the limit");
        assertEquals(30f, 0f + allowance * CameraComponent.TURN_SCALE, 1e-3f, "and it lands on it");
        assertTrue(allowance < 400f, "less than was asked, because the limit bit");
    }

    /** Within the limits nothing is taken away — the common case must cost nothing. */
    @Test
    void anAskInsideTheLimitsIsUntouched() {
        CameraComponent camera = new CameraComponent();
        camera.pitchMin = -45f;
        camera.pitchMax = 45f;
        assertEquals(100f, camera.allowedPitchDelta(0f, 100f), 1e-3f, "15 degrees, well inside 45");
    }

    /** ⚠️ Vanilla's own limits mean "no opinion", and must not round-trip the arithmetic. */
    @Test
    void theDefaultLimitsChangeNothing() {
        CameraComponent camera = new CameraComponent();
        assertEquals(1234f, camera.allowedPitchDelta(80f, 1234f), 1e-3f,
                "a component nobody configured must hand the ask straight through, however absurd");
    }

    /** Pitch has no wrap-around to worry about, and must not acquire one. */
    @Test
    void thePitchIsAPlainInterpolation() {
        CameraComponent camera = lagging(1f);
        camera.followTowards(0f, -80f, 1f / 60f);   // place it
        camera.followTowards(0f, 80f, 0.5f);
        assertEquals(0f, camera.pitch(), 1e-3f, "halfway from -80 to 80 is 0");
    }
}

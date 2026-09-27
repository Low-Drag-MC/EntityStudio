package com.lowdragmc.entitystudio.runtime.camera;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The one piece of the camera layer that is arithmetic, tested without a window.</b>
 *
 * <p>Everything else about the camera is "did the two vanilla events change what got drawn", which
 * needs a client and lives in {@code CameraScenario}. This is the part that can be wrong on its own:
 * how far an arm moves toward the body in a given amount of time, and how far a camera lets the view
 * be pitched.
 */
class CameraLagTest {

    private static SpringArmComponent lagging(float speed) {
        SpringArmComponent arm = new SpringArmComponent();
        arm.rotationLagSpeed = speed;
        return arm;
    }

    /**
     * Zero is instant — Unreal's convention, and what makes a fresh component behave like vanilla.
     *
     * <p>⚠️ If this were "very slow" rather than "off", every prefab that added an arm to change
     * the third-person distance would also, silently, acquire a camera that never quite points where
     * the player is looking.
     */
    @Test
    void zeroSpeedIsInstant() {
        SpringArmComponent arm = lagging(0f);
        // ⚠️ Placed FIRST, and that is the whole difference between this test and a green one that
        // asserts nothing. The first call always jumps — see the test below — so a version that
        // called followTowards once was exercising that path and would have passed just as happily
        // against a zero speed that froze the arm instead of tracking it. Found by a mutation
        // (`<= 0f` → `< 0f`) surviving: the second gate hid the one under test.
        arm.followTowards(0f, 0f, 1f / 60f);

        arm.followTowards(90f, 30f, 1f / 60f);
        assertEquals(90f, arm.yaw(), 1e-4f);
        assertEquals(30f, arm.pitch(), 1e-4f);
    }

    /**
     * ⚠️ The first frame jumps, however much lag is configured.
     *
     * <p>"Catch up with the body" and "have never been anywhere" are the same state in the fields
     * alone, so without this a lagging arm would spend its first seconds swinging round from
     * zero — most visibly on the frame a prefab is mounted.
     */
    @Test
    void theFirstFrameJumpsRatherThanEasingInFromNowhere() {
        SpringArmComponent arm = lagging(1f);
        arm.followTowards(90f, 0f, 1f / 60f);
        assertEquals(90f, arm.yaw(), 1e-4f, "the first frame has no previous angle to ease from");

        arm.followTowards(180f, 0f, 1f / 60f);
        assertTrue(arm.yaw() < 100f,
                "and every frame after it eases, got " + arm.yaw());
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
        SpringArmComponent arm = lagging(1f);
        arm.followTowards(0f, 0f, 1f / fps);   // place it
        for (int i = 0; i < fps; i++) {
            arm.followTowards(100f, 0f, 1f / fps);
        }
        return arm.yaw();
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
        SpringArmComponent arm = lagging(1f);
        arm.followTowards(179f, 0f, 1f / 60f);   // place it

        arm.followTowards(-179f, 0f, 0.5f);      // alpha = 0.5, so halfway
        float yaw = arm.yaw();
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
        SpringArmComponent arm = lagging(1f);
        arm.followTowards(0f, -80f, 1f / 60f);   // place it
        arm.followTowards(0f, 80f, 0.5f);
        assertEquals(0f, arm.pitch(), 1e-3f, "halfway from -80 to 80 is 0");
    }

    // ---- the other lag: where the pivot is, rather than where it points ----

    private static SpringArmComponent trailing(float speed) {
        SpringArmComponent arm = new SpringArmComponent();
        arm.positionLagSpeed = speed;
        return arm;
    }

    /** Where the pivot is left after being told the body is at {@code (x, y, z)}. */
    private static Vector3d follow(SpringArmComponent arm, double x, double y, double z, float seconds) {
        return arm.followPivotTowards(new Vector3d(x, y, z), seconds, new Vector3d());
    }

    /**
     * Zero is instant here too, and for the same reason: adding an arm to change the third-person
     * distance must not quietly also make it trail.
     *
     * <p>⚠️ Placed first. The first call always jumps, so a version that called this once would be
     * exercising that path and would pass just as happily against a zero speed that froze the pivot
     * — the mistake this file already caught once, in {@link #zeroSpeedIsInstant}.
     */
    @Test
    void zeroPositionSpeedIsInstant() {
        SpringArmComponent arm = trailing(0f);
        follow(arm, 0, 64, 0, 1f / 60f);

        Vector3d at = follow(arm, 3, 64, 0, 1f / 60f);
        assertEquals(3.0, at.x, 1e-6, "with no lag the pivot is simply where the body is");
    }

    /** ⭐ The same frame-rate independence {@link #catchUpIsPerSecondNotPerFrame} asserts for the yaw. */
    @Test
    void thePivotCatchesUpPerSecondNotPerFrame() {
        double trailed60 = pivotAfterOneSecond(60);
        double trailed240 = pivotAfterOneSecond(240);

        assertEquals(6.32, trailed60, 0.15, "60 fps should cover 1 - e^-1 of a ten block gap");
        assertEquals(6.32, trailed240, 0.15, "and 240 fps the same");
        assertTrue(Math.abs(trailed60 - trailed240) < 0.1,
                "the two frame rates disagree by " + Math.abs(trailed60 - trailed240) + " blocks");
    }

    /** One second of chasing a body ten blocks away, at {@code fps} frames per second. */
    private static double pivotAfterOneSecond(int fps) {
        SpringArmComponent arm = trailing(1f);
        follow(arm, 0, 64, 0, 1f / fps);   // place it
        Vector3d at = null;
        for (int i = 0; i < fps; i++) {
            at = follow(arm, 10, 64, 0, 1f / fps);
        }
        return at.x;
    }

    /**
     * ⚠️ <b>The cap is on how far behind it may be, and nothing else.</b>
     *
     * <p>Lag is a fraction of the remaining gap per second, so a body that keeps accelerating keeps
     * gaining on it. Without the clamp "a camera that trails a little" becomes "a camera in the next
     * chunk" on anything fast, and it is the fast things — an elytra, a mount — that want lag most.
     */
    @Test
    void theLagIsCappedWhenAMaximumIsSet() {
        SpringArmComponent arm = trailing(1f);
        arm.lagMaxDistance = 2f;
        follow(arm, 0, 64, 0, 1f / 60f);   // place it

        // one frame at 60fps covers 1/60th of the gap, so an unclamped pivot would sit 9.83 back
        Vector3d at = follow(arm, 10, 64, 0, 1f / 60f);

        assertEquals(8.0, at.x, 1e-6, "two blocks behind the body at ten, and no further");
    }

    /** Zero means no limit — Unreal's convention, and the default. */
    @Test
    void noMaximumMeansNoClamp() {
        SpringArmComponent arm = trailing(1f);
        follow(arm, 0, 64, 0, 1f / 60f);   // place it

        Vector3d at = follow(arm, 10, 64, 0, 1f / 60f);

        assertTrue(at.x < 1.0, "a sixtieth of the way to ten is 0.167, got " + at.x);
    }

    /**
     * ⚠️⚠️ <b>A teleport is not something to catch up with.</b>
     *
     * <p>A portal, a respawn or an ender pearl moves the body further in one frame than it could
     * travel in a minute; easing toward that flies the camera through everything in between for as
     * long as the easing takes.
     */
    @Test
    void aTeleportIsNotEasedTowards() {
        SpringArmComponent arm = trailing(1f);
        follow(arm, 0, 64, 0, 1f / 60f);   // place it

        Vector3d at = follow(arm, 4000, 64, -2000, 1f / 60f);

        assertEquals(4000.0, at.x, 1e-6, "the pivot is simply there");
        assertEquals(-2000.0, at.z, 1e-6);
    }

    /**
     * ⚠️ <b>And the test above must not be a licence to snap whenever the camera is far behind.</b>
     *
     * <p>The two are different questions — "did the body jump" and "is the camera a long way back" —
     * and a slow lag behind a fast body answers yes to the second all the time. Getting this wrong
     * makes the camera pop exactly when the setting is working hardest, which reads as a bug in the
     * lag rather than in the snap.
     */
    @Test
    void beingFarBehindIsNotATeleport() {
        SpringArmComponent arm = trailing(0.5f);
        follow(arm, 0, 64, 0, 1f / 20f);   // place it

        // a body crossing 20 blocks a second, in one-block steps, for a second and a half
        Vector3d at = null;
        for (int step = 1; step <= 30; step++) {
            at = follow(arm, step, 64, 0, 1f / 20f);
        }

        double behind = 30 - at.x;
        assertTrue(behind > 16.0,
                "this body has outrun the snap distance, which is the point: behind by " + behind);
        assertTrue(at.x > 0.5, "and the pivot has been moving the whole time, at " + at.x);
    }
}

package com.lowdragmc.entitystudio.core.warp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import org.junit.jupiter.api.Test;

/** {@link WarpModifier#warpRotation}: the four methods, the two types, the offsets — on a body that stands still. */
class WarpRotationTest {

    private static final float EPS = 1e-2f;

    /** A 1 s clip with no travel and no turn, one window over it, the body at the origin facing +z. */
    private static WarpFixtures.Body still(WarpModifier modifier) {
        Clip clip = WarpFixtures.travel("still", 1f, 0f, 0f, 0f);
        Montage montage = WarpFixtures.montage(new NotifyEvent[] {WarpFixtures.window(1, 0f, 1f, modifier)}, clip);
        return new WarpFixtures.Body(montage, clip);
    }

    private static SkewWarpModifier.Builder rotation() {
        return SkewWarpModifier.builder().warpTargetName("target").warpTranslation(false);
    }

    /** Facing the target at +x from the origin is yaw −90. */
    private static final float FACE_TARGET = -90f;

    @Test
    void slerpFacesTheTargetByTheEndOfTheWindow() {
        WarpFixtures.Body body =
                still(rotation().rotationType(WarpRotationType.FACING).build());
        body.targets.addOrUpdate(WarpTarget.at("target", 4f, 0f, 0f, 0f));
        body.run(0.5f, 0.05f);
        assertTrue(body.yaw < 0f && body.yaw > FACE_TARGET, "on its way: " + body.yaw);
        body.run(1f, 0.05f);
        assertEquals(FACE_TARGET, body.yaw, EPS);
    }

    @Test
    void defaultTypeMatchesTheTargetsFacingAndTheOffsetAdds() {
        WarpFixtures.Body body = still(rotation().build());
        body.targets.addOrUpdate(WarpTarget.at("target", 4f, 0f, 0f, 30f));
        body.run(1f, 0.05f);
        assertEquals(30f, body.yaw, EPS, "the target's own yaw, not the direction to it");

        WarpFixtures.Body offset =
                still(rotation().additionalRotationOffset(180f).build());
        offset.targets.addOrUpdate(WarpTarget.at("target", 4f, 0f, 0f, 30f));
        offset.run(1f, 0.05f);
        assertEquals(WarpMath.wrapDeg(210f), offset.yaw, EPS, "the deprecated Opposite* types, as an offset");
    }

    /**
     * ⚠️ Unreal's comment on the field says a multiplier of 0.5 reaches the target in half the
     * window. The arithmetic below it does not do that: each tick closes {@code dt / (remaining ×
     * multiplier)} of what is left, which is a faster approach — the remaining angle falls with the
     * <i>square</i> of the remaining time for 0.5 — but only arrives when the window does. The
     * transcription keeps the arithmetic, so this pins what it actually does.
     */
    @Test
    void theTimeMultiplierClosesFasterAndStillArrives() {
        WarpFixtures.Body plain = still(rotation().build());
        plain.targets.addOrUpdate(WarpTarget.at("target", 4f, 0f, 0f, 90f));
        plain.run(0.5f, 0.05f);
        assertEquals(45f, plain.yaw, EPS, "without it, halfway at half time");

        WarpFixtures.Body body =
                still(rotation().warpRotationTimeMultiplier(0.5f).build());
        body.targets.addOrUpdate(WarpTarget.at("target", 4f, 0f, 0f, 90f));
        body.run(0.5f, 0.05f);
        assertTrue(body.yaw > 65f && body.yaw < 90f, "well ahead of halfway, not there yet: " + body.yaw);
        body.run(1f, 0.05f);
        assertEquals(90f, body.yaw, EPS, "and it arrives with the window");
    }

    @Test
    void clampedRateNeverTurnsFasterThanAllowed() {
        WarpFixtures.Body body = still(rotation()
                .rotationMethod(WarpRotationMethod.SLERP_WITH_CLAMPED_RATE)
                .warpMaxRotationRate(90f)
                .build());
        body.targets.addOrUpdate(WarpTarget.at("target", 4f, 0f, 0f, 170f));
        float previous = 0f;
        for (int i = 0; i < 20; i++) {
            body.tick(0.05f);
            assertTrue(
                    Math.abs(WarpMath.deltaAngleDeg(previous, body.yaw)) <= 90f * 0.05f + 1e-3f,
                    "tick " + i + ": " + previous + " -> " + body.yaw);
            previous = body.yaw;
        }
        assertEquals(90f, body.yaw, EPS, "a second at ninety degrees a second");
    }

    @Test
    void constantRateTurnsAtExactlyTheRateAndSnapsInsideTheLastStep() {
        WarpFixtures.Body body = still(rotation()
                .rotationMethod(WarpRotationMethod.CONSTANT_RATE)
                .warpMaxRotationRate(90f)
                .build());
        body.targets.addOrUpdate(WarpTarget.at("target", 4f, 0f, 0f, 47f));
        body.tick(0.05f);
        assertEquals(4.5f, body.yaw, EPS, "the first tick turns the rate, not a slerp fraction");
        body.run(0.5f, 0.05f);
        assertEquals(45f, body.yaw, EPS);
        body.tick(0.05f);
        assertEquals(47f, body.yaw, EPS, "within one step: exactly there");
        body.tick(0.05f);
        assertEquals(47f, body.yaw, EPS);
    }

    @Test
    void scaleStretchesTheAnimationsOwnTurn() {
        // the clip turns +90° about +y over the second, which is a body turn of −90; the target
        // asks for −180, so every tick's turn is doubled
        Clip clip = WarpFixtures.turning("turn", 1f, 0f, (float) Math.toRadians(90));
        WarpModifier modifier = rotation()
                .rotationMethod(WarpRotationMethod.SCALE)
                .warpMaxRotationRate(3600f)
                .build();
        Montage montage = WarpFixtures.montage(new NotifyEvent[] {WarpFixtures.window(1, 0f, 1f, modifier)}, clip);
        WarpFixtures.Body body = new WarpFixtures.Body(montage, clip);
        body.targets.addOrUpdate(WarpTarget.at("target", 0f, 0f, 4f, -180f));
        // the clip's own first tick of turn: a lerped quaternion does not turn evenly, so measure it
        float[] own = new float[4];
        body.ctx.extract(0f, 0.05f, own);
        float ownTurn = WarpMath.modelYawToBodyDeg(own[3]);
        assertTrue(ownTurn < 0f, "the clip turns the body toward negative yaw: " + ownTurn);
        body.tick(0.05f);
        assertEquals(2f * ownTurn, body.yaw, EPS, "twice the clip's own turn this tick");
        body.run(1f, 0.05f);
        assertEquals(180f, Math.abs(body.yaw), EPS);

        // with no turn in the animation there is nothing to scale
        WarpFixtures.Body flat = still(rotation()
                .rotationMethod(WarpRotationMethod.SCALE)
                .warpMaxRotationRate(3600f)
                .build());
        flat.targets.addOrUpdate(WarpTarget.at("target", 4f, 0f, 0f, 90f));
        flat.run(1f, 0.05f);
        assertEquals(0f, flat.yaw, EPS);

        // and the rate bounds the scaled turn per tick, as Unreal clamps it (RootMotionModifier.cpp:590)
        WarpFixtures.Body capped = new WarpFixtures.Body(
                WarpFixtures.montage(
                        new NotifyEvent[] {
                            WarpFixtures.window(
                                    1,
                                    0f,
                                    1f,
                                    rotation()
                                            .rotationMethod(WarpRotationMethod.SCALE)
                                            .warpMaxRotationRate(10f)
                                            .build())
                        },
                        clip),
                clip);
        capped.targets.addOrUpdate(WarpTarget.at("target", 0f, 0f, 4f, -180f));
        capped.tick(0.05f);
        assertEquals(0.5f, Math.abs(capped.yaw), EPS, "ten degrees a second is half a degree a tick");
    }

    @Test
    void theAnimationsOwnTurnIsKeptWhenRotationIsNotWarped() {
        Clip clip = WarpFixtures.turning("turn", 1f, 0f, (float) Math.toRadians(90));
        WarpModifier modifier = rotation().warpRotation(false).build();
        Montage montage = WarpFixtures.montage(new NotifyEvent[] {WarpFixtures.window(1, 0f, 1f, modifier)}, clip);
        WarpFixtures.Body body = new WarpFixtures.Body(montage, clip);
        body.targets.addOrUpdate(WarpTarget.at("target", 4f, 0f, 0f, 90f));
        body.run(1f, 0.05f);
        assertEquals(-90f, body.yaw, EPS, "the clip's +90 about +y is the body's −90, untouched");
    }

    /**
     * ⚠️ The two pause bits mean <b>different</b> things for rotation, and a still clip cannot tell
     * them apart: {@code warpingPaused} hands back the animation's own turn, {@code rootMotionPaused}
     * hands back nothing, and with no turn in the animation both are zero. So this one turns.
     */
    @Test
    void theTwoPausesAreNotTheSameThingForRotation() {
        Clip clip = WarpFixtures.turning("turn", 1f, 0f, (float) Math.toRadians(90));
        WarpModifier modifier = rotation().build();
        Montage montage = WarpFixtures.montage(new NotifyEvent[] {WarpFixtures.window(1, 0f, 1f, modifier)}, clip);

        WarpFixtures.Body warpingOff = new WarpFixtures.Body(montage, clip);
        warpingOff.targets.addOrUpdate(
                WarpTarget.at("target", 0f, 0f, 4f, -180f).withPaused(true, false));
        warpingOff.run(1f, 0.05f);
        assertEquals(-90f, warpingOff.yaw, EPS, "warping paused: the clip's own 90° turn, not the target's 180°");

        WarpFixtures.Body frozen = new WarpFixtures.Body(montage, clip);
        frozen.targets.addOrUpdate(WarpTarget.at("target", 0f, 0f, 4f, -180f).withPaused(false, true));
        frozen.run(1f, 0.05f);
        assertEquals(0f, frozen.yaw, EPS, "root motion paused: no turn at all, not even the clip's");
    }

    @Test
    void thePausesApplyToRotationToo() {
        WarpFixtures.Body body = still(rotation().build());
        body.targets.addOrUpdate(WarpTarget.at("target", 4f, 0f, 0f, 90f).withPaused(true, false));
        body.run(1f, 0.05f);
        assertEquals(0f, body.yaw, EPS, "warping paused: the animation's own turn, which is none");
        body.targets.addOrUpdate(WarpTarget.at("target", 4f, 0f, 0f, 90f).withPaused(false, true));
        body.trackPosition = 0f;
        body.run(1f, 0.05f);
        assertEquals(0f, body.yaw, EPS, "root motion paused: no turn at all");
    }
}

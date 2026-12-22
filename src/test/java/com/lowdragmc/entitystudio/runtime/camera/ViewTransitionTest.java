package com.lowdragmc.entitystudio.runtime.camera;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * How far along a blend between two views is at each moment, by each pace — the numbers Unreal's
 * {@code FViewTargetTransitionParams::GetBlendAlpha} gives. That a client's frame is drawn from them is
 * {@code es_camera}'s to say.
 */
class ViewTransitionTest {

    @Test
    void everyPaceStartsAtTheOldViewAndEndsAtTheNew() {
        for (ViewBlendFunction function : ViewBlendFunction.values()) {
            assertEquals(0f, function.alpha(0f, 2f), 1e-6f, function.name());
            assertEquals(1f, function.alpha(1f, 2f), 1e-6f, function.name());
            assertEquals(1f, function.alpha(3f, 2f), 1e-6f, function.name() + " past the end");
            assertEquals(0f, function.alpha(-1f, 2f), 1e-6f, function.name() + " before the start");
        }
    }

    @Test
    void theCameraBeingLeftSaysHowAndTheOneTakingOverWhenItSaysNothing() {
        CameraComponent slow = new CameraComponent();
        slow.blendTime = 2f;
        CameraComponent quick = new CameraComponent();
        quick.blendTime = 0.5f;
        CameraComponent silent = new CameraComponent();
        assertEquals(2f, CameraComponent.handOver(slow, quick).blendTime());
        assertEquals(0.5f, CameraComponent.handOver(silent, quick).blendTime());
        assertEquals(0.5f, CameraComponent.handOver(null, quick).blendTime());
        assertEquals(0.5f, CameraComponent.handOver(quick, null).blendTime());
        assertFalse(CameraComponent.handOver(silent, null).blends());
        assertFalse(CameraComponent.handOver(null, silent).blends());
    }

    @Test
    void eachPaceIsUnrealsAtAQuarter() {
        float t = 0.25f;
        assertEquals(0.25f, ViewBlendFunction.LINEAR.alpha(t, 2f), 1e-6f);
        // FMath::CubicInterp(0, 0, 1, 0, t) = 3t² − 2t³
        assertEquals(0.15625f, ViewBlendFunction.CUBIC.alpha(t, 2f), 1e-6f);
        assertEquals(0.015625f, ViewBlendFunction.EASE_IN.alpha(t, 3f), 1e-6f);
        assertEquals(0.6299605f, ViewBlendFunction.EASE_OUT.alpha(t, 3f), 1e-6f);
        // FMath::InterpEaseInOut: the first half an ease in, scaled to half the way
        assertEquals(0.0625f, ViewBlendFunction.EASE_IN_OUT.alpha(t, 3f), 1e-6f);
        assertEquals(0.9375f, ViewBlendFunction.EASE_IN_OUT.alpha(0.75f, 3f), 1e-6f);
        assertEquals(0.5f, ViewBlendFunction.EASE_IN_OUT.alpha(0.5f, 3f), 1e-6f);
    }

    @Test
    void anEaseOutWithNoExponentIsLinearRatherThanInfinite() {
        assertEquals(0.25f, ViewBlendFunction.EASE_OUT.alpha(0.25f, 0f), 1e-6f);
    }

    @Test
    void aTransitionPacesItsTimeAndACutIsAlreadyThere() {
        ViewTransition half = new ViewTransition(0.5f, ViewBlendFunction.LINEAR, 2f, false);
        assertTrue(half.blends());
        assertEquals(0.5f, half.alpha(0.25f), 1e-6f);
        assertEquals(1f, half.alpha(0.6f), 1e-6f);
        assertFalse(ViewTransition.CUT.blends());
        assertEquals(1f, ViewTransition.CUT.alpha(0f), 1e-6f);
    }

    @Test
    void aTimeThatIsNoPositiveNumberCuts() {
        for (float time : new float[] {-1f, Float.NaN, Float.POSITIVE_INFINITY}) {
            ViewTransition how = new ViewTransition(time, null, Float.NaN, false);
            assertFalse(how.blends(), "" + time);
            assertEquals(1f, how.alpha(0f), 1e-6f);
            assertEquals(ViewBlendFunction.CUBIC, how.function());
            assertEquals(2f, how.exponent());
        }
    }

    @Test
    void unrealsDefaultsSetOffAndSettleGently() {
        ViewTransition of = ViewTransition.of(1f);
        assertEquals(ViewBlendFunction.CUBIC, of.function());
        assertEquals(2f, of.exponent());
        assertFalse(of.lockOutgoing());
    }

    @Test
    void aCamerasSteeringBlendIsItsThreeSettings() {
        CameraComponent camera = new CameraComponent();
        assertFalse(camera.steerTransition().blends(), "a camera cuts unless told to blend");
        camera.steerBlendTime = 0.5f;
        camera.steerBlendFunction = ViewBlendFunction.EASE_OUT;
        camera.steerBlendExponent = 3f;
        ViewTransition how = camera.steerTransition();
        assertEquals(0.5f, how.blendTime());
        assertEquals(ViewBlendFunction.EASE_OUT, how.function());
        assertEquals(3f, how.exponent());
        assertFalse(how.lockOutgoing());
    }
}

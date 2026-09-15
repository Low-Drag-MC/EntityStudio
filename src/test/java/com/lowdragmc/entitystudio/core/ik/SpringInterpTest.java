package com.lowdragmc.entitystudio.core.ik;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Unreal's spring interpolators, checked against what a spring does: approach, settle, and (undamped) ring. */
class SpringInterpTest {

    private static final float DT = 1f / 60f;

    @Test
    void aCriticallyDampedFloatApproachesWithoutOvershootAndSettles() {
        SpringInterp.FloatState state = new SpringInterp.FloatState();
        float value = 0f;
        float previous = 0f;
        for (int i = 0; i < 120; i++) {
            value = SpringInterp.interp(value, 1f, state, 250f, 1f, DT, 1f, 0f);
            assertTrue(value >= previous - 1e-6f, "monotone: " + previous + " then " + value);
            assertTrue(value <= 1f + 1e-4f, "never past the target: " + value);
            previous = value;
        }
        assertEquals(1f, value, 1e-3f, "settled after two seconds");
        assertEquals(0f, state.velocity(), 1e-2f, "and at rest");
    }

    @Test
    void aStifferSpringGetsThereSooner() {
        SpringInterp.FloatState soft = new SpringInterp.FloatState();
        SpringInterp.FloatState stiff = new SpringInterp.FloatState();
        float a = 0f;
        float b = 0f;
        for (int i = 0; i < 10; i++) {
            a = SpringInterp.interp(a, 1f, soft, 250f, 1f, DT, 1f, 0f);
            b = SpringInterp.interp(b, 1f, stiff, 1000f, 1f, DT, 1f, 0f);
        }
        assertTrue(b > a, "stiff " + b + " ahead of soft " + a);
        assertTrue(a > 0.1f && a < 0.9f, "and the soft one is on its way: " + a);
    }

    @Test
    void noDampingRingsThroughTheTarget() {
        SpringInterp.FloatState state = new SpringInterp.FloatState();
        float value = 0f;
        boolean crossed = false;
        for (int i = 0; i < 60; i++) {
            value = SpringInterp.interp(value, 1f, state, 250f, 0f, DT, 1f, 0f);
            crossed |= value > 1.2f;
        }
        assertTrue(crossed, "an undamped spring overshoots");
    }

    @Test
    void anUnderdampedSpringOvershootsAndStillSettles() {
        SpringInterp.FloatState state = new SpringInterp.FloatState();
        float value = 0f;
        float peak = 0f;
        for (int i = 0; i < 240; i++) {
            value = SpringInterp.interp(value, 1f, state, 250f, 0.3f, DT, 1f, 0f);
            peak = Math.max(peak, value);
        }
        assertTrue(peak > 1.05f, "a damping of 0.3 overshoots: " + peak);
        assertEquals(1f, value, 1e-2f, "and settles");
    }

    @Test
    void anOverdampedSpringCrawlsAndAZeroStepDoesNothing() {
        SpringInterp.FloatState state = new SpringInterp.FloatState();
        float value = 0f;
        for (int i = 0; i < 10; i++) {
            value = SpringInterp.interp(value, 1f, state, 250f, 3f, DT, 1f, 0f);
        }
        assertTrue(value > 0f && value < 0.5f, "over-damped after ten frames: " + value);
        float held = SpringInterp.interp(value, 1f, state, 250f, 3f, 0f, 1f, 0f);
        assertEquals(value, held, 0f, "no time, no motion");
    }

    @Test
    void theVectorFormSpringsEveryLaneAndTheQuaternionFormTurnsTowardsItsTarget() {
        SpringInterp.VectorState vs = new SpringInterp.VectorState();
        Vector3f v = new Vector3f(0f, 0f, 0f);
        for (int i = 0; i < 120; i++) {
            SpringInterp.interp(v, new Vector3f(1f, -2f, 0.5f), vs, 250f, 1f, DT, 1f, 0f);
        }
        assertEquals(1f, v.x, 1e-3f);
        assertEquals(-2f, v.y, 1e-3f);
        assertEquals(0.5f, v.z, 1e-3f);

        Quaternionf target = new Quaternionf().rotateY((float) Math.toRadians(60));
        assertTurnsTo(target);
        // the same rotation written the other way round (−q): the spring must take the short way still
        assertTurnsTo(new Quaternionf(-target.x, -target.y, -target.z, -target.w));
    }

    private static void assertTurnsTo(Quaternionf target) {
        SpringInterp.QuatState qs = new SpringInterp.QuatState();
        Quaternionf q = new Quaternionf();
        float previousAngle = 0f;
        for (int i = 0; i < 120; i++) {
            SpringInterp.interp(q, target, qs, 450f, 1f, DT, 1f, 0f);
            float angle = (float) Math.toDegrees(2 * Math.acos(Math.min(1f, Math.abs(q.w))));
            assertTrue(angle >= previousAngle - 0.5f, "turning one way: " + previousAngle + " then " + angle);
            assertTrue(angle <= 60.5f, "never past the target: " + angle);
            assertEquals(1f, q.lengthSquared(), 1e-4f, "kept unit");
            previousAngle = angle;
        }
        assertEquals(60f, previousAngle, 0.5f, "arrived");
    }

    @Test
    void invExpApproxIsCloseToTheRealThingWhereASpringUsesIt() {
        for (float x = 0f; x <= 1f; x += 0.1f) {
            assertEquals(Math.exp(-x), SpringInterp.invExpApprox(x), 0.01, "at " + x);
        }
    }
}

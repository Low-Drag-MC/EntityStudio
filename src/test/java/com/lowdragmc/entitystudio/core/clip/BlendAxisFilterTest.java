package com.lowdragmc.entitystudio.core.clip;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * One axis of a blend space's input smoothing, against what Unreal's {@code FFIRFilterTimeBased}
 * answers ({@code AnimInterpFilter.cpp}) — the six types, the speed limit, the clamp, and the fold
 * round a wrapping axis that the withered report came down to.
 */
class BlendAxisFilterTest {

    private static final float DT = 1f / 60f;
    private static final float E = (float) Math.E;

    private static BlendSpace.Axis axis(float min, float max, boolean wrap, BlendSpace.Smoothing smoothing) {
        return new BlendSpace.Axis("A", min, max, 4, true, wrap, smoothing);
    }

    private static BlendSpace.Axis speedAxis(BlendSpace.Smoothing smoothing) {
        return axis(0f, 100f, false, smoothing);
    }

    private static BlendSpace.Axis directionAxis(boolean wrap, BlendSpace.Smoothing smoothing) {
        return axis(-180f, 180f, wrap, smoothing);
    }

    private static float run(BlendAxisFilter filter, BlendSpace.Axis axis, float input, int frames) {
        float out = filter.output();
        for (int i = 0; i < frames; i++) {
            out = filter.update(input, axis, DT);
        }
        return out;
    }

    // ---- starting

    @Test
    void theFirstInputIsTakenAsItIsByEveryType() {
        for (BlendSpace.SmoothingType type : BlendSpace.SmoothingType.values()) {
            BlendAxisFilter filter = new BlendAxisFilter();
            BlendSpace.Axis a = speedAxis(BlendSpace.Smoothing.of(0.5f, type));
            assertEquals(70f, filter.update(70f, a, DT), 1e-5f, type + " eased in from nothing");
            // ⚠️ Including Ease In/Out, whose newest input weighs nothing: Unreal answers 0 here
            // (CalculateFilteredOutput with no weight), and a state re-entry would flash to 0
        }
    }

    /** A paused preview evaluates at dt = 0; Unreal's filter would answer its initial 0 until it moves. */
    @Test
    void theFirstInputIsTakenEvenOnAFrameOfNoLength() {
        BlendAxisFilter filter = new BlendAxisFilter();
        assertEquals(42f, filter.update(42f,
                speedAxis(BlendSpace.Smoothing.of(0.5f, BlendSpace.SmoothingType.SPRING_DAMPER)), 0f), 0f);
    }

    @Test
    void aResetTakesTheNextInputAsItIs() {
        BlendAxisFilter filter = new BlendAxisFilter();
        BlendSpace.Axis a = speedAxis(BlendSpace.Smoothing.of(0.5f, BlendSpace.SmoothingType.EXPONENTIAL));
        run(filter, a, 10f, 60);
        filter.reset();
        assertEquals(90f, filter.update(90f, a, DT), 0f);
    }

    @Test
    void noSmoothingTimeFollowsTheInputExactly() {
        BlendAxisFilter filter = new BlendAxisFilter();
        BlendSpace.Axis a = speedAxis(BlendSpace.Smoothing.NONE);
        filter.update(0f, a, DT);
        assertEquals(100f, filter.update(100f, a, DT), 0f);
        assertEquals(3f, filter.update(3f, a, DT), 0f);
    }

    /** Unreal starts its filter again when the type or the time changes (NeedsUpdate). */
    @Test
    void changingTheTypeStartsAgainFromTheInput() {
        BlendAxisFilter filter = new BlendAxisFilter();
        run(filter, speedAxis(BlendSpace.Smoothing.of(0.5f, BlendSpace.SmoothingType.EXPONENTIAL)), 0f, 30);
        BlendSpace.Axis spring = speedAxis(BlendSpace.Smoothing.of(0.5f, BlendSpace.SmoothingType.SPRING_DAMPER));
        assertEquals(80f, filter.update(80f, spring, DT), 0f);
    }

    /**
     * A paused preview evaluates at dt = 0, and must still show the pose at its parameters — the
     * blend space editor's scenario pauses, moves the blend point and fingerprints the skeleton.
     * Unreal's paused preview ticks real time at a play rate of 0, so its filter keeps following;
     * taking the input is the equivalent here.
     */
    @Test
    void aFrameOfNoLengthTakesTheInputAsItIs() {
        BlendAxisFilter filter = new BlendAxisFilter();
        BlendSpace.Axis a = speedAxis(BlendSpace.Smoothing.of(0.5f, BlendSpace.SmoothingType.SPRING_DAMPER));
        run(filter, a, 0f, 30);
        assertEquals(75f, filter.update(75f, a, 0f), 0f);
        assertEquals(75f, filter.update(75f, a, DT), 1e-4f, "and it carries on from there, at rest");
    }

    @Test
    void aFrameTooShortToCountLeavesTheOutputAlone() {
        BlendAxisFilter filter = new BlendAxisFilter();
        BlendSpace.Axis a = speedAxis(BlendSpace.Smoothing.of(0.5f, BlendSpace.SmoothingType.EXPONENTIAL));
        filter.update(0f, a, DT);
        assertEquals(0f, filter.update(100f, a, BlendAxisFilter.MIN_DELTA_TIME / 2f), 0f);
    }

    // ---- Exponential

    /** One step is ExponentialSmoothingApprox at a time constant of the Smoothing Time over e. */
    @Test
    void anExponentialClosesTheGapWithATimeConstantOfTheTimeOverE() {
        BlendAxisFilter filter = new BlendAxisFilter();
        BlendSpace.Axis a = speedAxis(BlendSpace.Smoothing.of(0.5f, BlendSpace.SmoothingType.EXPONENTIAL));
        filter.update(0f, a, DT);
        float expected = 100f * (1f - (float) Math.exp(-DT / (0.5f / E)));
        assertEquals(expected, filter.update(100f, a, DT), 1e-4f);
    }

    /** exp(−e): about 93% of a step is covered after one Smoothing Time — the tooltip's number. */
    @Test
    void anExponentialIsAbout93PercentThereAfterItsSmoothingTime() {
        BlendAxisFilter filter = new BlendAxisFilter();
        BlendSpace.Axis a = speedAxis(BlendSpace.Smoothing.of(0.5f, BlendSpace.SmoothingType.EXPONENTIAL));
        filter.update(0f, a, DT);
        float out = run(filter, a, 100f, 30);
        assertEquals(100f * (1f - (float) Math.exp(-E)), out, 0.2f);
    }

    @Test
    void maxSpeedLimitsHowFastAnExponentialMoves() {
        BlendAxisFilter filter = new BlendAxisFilter();
        BlendSpace.Axis a = directionAxis(false,
                new BlendSpace.Smoothing(0.2f, BlendSpace.SmoothingType.EXPONENTIAL, 1f, 90f));
        float previous = filter.update(0f, a, DT);
        for (int i = 0; i < 30; i++) {
            float next = filter.update(170f, a, DT);
            assertTrue(next - previous <= 90f * DT + 1e-4f, "moved " + (next - previous) + " in one frame");
            previous = next;
        }
        assertEquals(90f * DT * 30, previous, 1e-3f, "and it went at exactly the limit all the way");
    }

    // ---- Spring Damper

    /**
     * Critically damped, the value lags an input moving at a steady rate by exactly its time
     * constant — {@code CriticallyDampedSmoothing}'s own description of what the time means.
     *
     * <p>Stepped at a millisecond: at 60 fps the input is a staircase whose treads lead the ramp by
     * half a frame on average, which shortens the measured lag by {@code rate · dt / 2} (0.25 here).
     */
    @Test
    void aCriticalSpringLagsASteadyRampByItsTimeConstant() {
        BlendAxisFilter filter = new BlendAxisFilter();
        BlendSpace.Axis a = axis(-10000f, 10000f, false,
                BlendSpace.Smoothing.of(0.5f, BlendSpace.SmoothingType.SPRING_DAMPER));
        float dt = 1e-3f;
        float input = 0f;
        float out = filter.update(input, a, dt);
        for (int i = 0; i < 10_000; i++) {
            input += 30f * dt;
            out = filter.update(input, a, dt);
        }
        assertEquals(30f * (0.5f / E), input - out, 0.05f);
    }

    @Test
    void aCriticalSpringNeverPassesItsTarget() {
        BlendAxisFilter filter = new BlendAxisFilter();
        BlendSpace.Axis a = axis(-1000f, 1000f, false,
                BlendSpace.Smoothing.of(0.3f, BlendSpace.SmoothingType.SPRING_DAMPER));
        filter.update(0f, a, DT);
        float highest = 0f;
        for (int i = 0; i < 240; i++) {
            highest = Math.max(highest, filter.update(100f, a, DT));
        }
        assertTrue(highest <= 100f + 1e-3f, "overshot to " + highest);
        assertEquals(100f, highest, 0.01f, "and it did get there");
    }

    @Test
    void anUnderdampedSpringOvershootsAndAnOverdampedOneIsSlower() {
        float under = peak(new BlendSpace.Smoothing(0.3f, BlendSpace.SmoothingType.SPRING_DAMPER, 0.3f, 0f));
        assertTrue(under > 105f, "a damping ratio of 0.3 should swing past, peaked at " + under);

        BlendAxisFilter critical = new BlendAxisFilter();
        BlendAxisFilter over = new BlendAxisFilter();
        BlendSpace.Axis criticalAxis = axis(-1000f, 1000f, false,
                new BlendSpace.Smoothing(0.3f, BlendSpace.SmoothingType.SPRING_DAMPER, 1f, 0f));
        BlendSpace.Axis overAxis = axis(-1000f, 1000f, false,
                new BlendSpace.Smoothing(0.3f, BlendSpace.SmoothingType.SPRING_DAMPER, 3f, 0f));
        critical.update(0f, criticalAxis, DT);
        over.update(0f, overAxis, DT);
        float c = run(critical, criticalAxis, 100f, 10);
        float o = run(over, overAxis, 100f, 10);
        assertTrue(o < c, "overdamped " + o + " should trail critical " + c);
    }

    /** The highest a step from 0 to 100 reaches, on an axis wide enough never to clamp it. */
    private static float peak(BlendSpace.Smoothing smoothing) {
        BlendSpace.Axis a = axis(-1000f, 1000f, false, smoothing);
        BlendAxisFilter filter = new BlendAxisFilter();
        filter.update(0f, a, DT);
        float highest = 0f;
        for (int i = 0; i < 240; i++) {
            highest = Math.max(highest, filter.update(100f, a, DT));
        }
        return highest;
    }

    /**
     * On an axis that does not wrap a spring stops at the end instead of swinging past it — there is
     * nothing out there to blend — and loses its outward speed, so it comes straight back when the
     * input does ({@code AnimInterpFilter.cpp:247-266}).
     */
    @Test
    void aSpringStopsAtTheEndOfAnAxisThatDoesNotWrap() {
        BlendSpace.Smoothing bouncy = new BlendSpace.Smoothing(0.3f, BlendSpace.SmoothingType.SPRING_DAMPER, 0.2f, 0f);
        BlendAxisFilter filter = new BlendAxisFilter();
        BlendSpace.Axis a = speedAxis(bouncy);
        filter.update(0f, a, DT);
        float highest = 0f;
        for (int i = 0; i < 120; i++) {
            highest = Math.max(highest, filter.update(100f, a, DT));
        }
        assertEquals(100f, highest, 0f, "the axis ends at 100");

        // the same spring on a wrapping axis swings past the end — there is no end, and the fold
        // brings the value back onto the axis when it is used
        BlendAxisFilter free = new BlendAxisFilter();
        BlendSpace.Axis circle = axis(0f, 100f, true, bouncy);
        free.update(80f, circle, DT);
        float freest = 0f;
        for (int i = 0; i < 120; i++) {
            freest = Math.max(freest, free.update(95f, circle, DT));
        }
        assertTrue(freest > 100f, "a wrapping axis has no end to stop at, peaked at " + freest);
    }

    @Test
    void maxSpeedLimitsASpringsRateToo() {
        BlendAxisFilter filter = new BlendAxisFilter();
        BlendSpace.Axis a = axis(-1000f, 1000f, false,
                new BlendSpace.Smoothing(0.1f, BlendSpace.SmoothingType.SPRING_DAMPER, 1f, 60f));
        float previous = filter.update(0f, a, DT);
        for (int i = 0; i < 120; i++) {
            float next = filter.update(500f, a, DT);
            assertTrue(Math.abs(next - previous) <= 60f * DT + 1e-4f, "moved " + (next - previous));
            previous = next;
        }
    }

    // ---- the windowed types

    /** Averaged: after a step, the answer is the share of the window that has seen the new value. */
    @Test
    void anAverageForgetsEverythingOlderThanItsWindow() {
        BlendAxisFilter filter = new BlendAxisFilter();
        BlendSpace.Axis a = speedAxis(BlendSpace.Smoothing.of(0.5f, BlendSpace.SmoothingType.AVERAGED));
        run(filter, a, 0f, 60);
        float halfWay = run(filter, a, 100f, 15);
        assertEquals(50f, halfWay, 4f, "half the window has seen 100");
        float done = run(filter, a, 100f, 16);
        assertEquals(100f, done, 0f, "and once the window has passed, nothing of 0 is left");
    }

    /** The more a type weighs its recent inputs, the sooner it answers a step. */
    @Test
    void theWindowedTypesAnswerAStepInOrderOfHowMuchTheyWeighTheNew() {
        float linear = afterStep(BlendSpace.SmoothingType.LINEAR);
        float averaged = afterStep(BlendSpace.SmoothingType.AVERAGED);
        float easeInOut = afterStep(BlendSpace.SmoothingType.EASE_IN_OUT);
        float cubic = afterStep(BlendSpace.SmoothingType.CUBIC);
        assertTrue(linear > averaged, "linear " + linear + " vs averaged " + averaged);
        assertTrue(averaged > easeInOut, "averaged " + averaged + " vs ease in/out " + easeInOut);
        // cubic keeps nearly full weight on recent inputs and drops the old ones late, so it sits
        // between the two
        assertTrue(cubic > averaged && cubic < linear, "cubic " + cubic);
    }

    private static float afterStep(BlendSpace.SmoothingType type) {
        BlendAxisFilter filter = new BlendAxisFilter();
        BlendSpace.Axis a = speedAxis(BlendSpace.Smoothing.of(0.5f, type));
        run(filter, a, 0f, 60);
        return run(filter, a, 100f, 6);
    }

    /**
     * A frame longer than the whole window leaves only the newest input in it, and Ease In/Out gives
     * the newest input no weight. Unreal's answer there is 0 ({@code CalculateFilteredOutput} with
     * nothing weighed); a Direction snapping to 0 — straight ahead — on a hitch is a pop, so this
     * answers the newest input instead.
     *
     * <p>⚠️ The first-frame test above cannot reach this: a fresh filter takes its input before any
     * window is averaged. The mutation sweep found that out.
     */
    @Test
    void aWindowLeftWithNothingOfWeightAnswersItsNewestInput() {
        BlendAxisFilter filter = new BlendAxisFilter();
        BlendSpace.Axis a = speedAxis(BlendSpace.Smoothing.of(0.2f, BlendSpace.SmoothingType.EASE_IN_OUT));
        run(filter, a, 50f, 20);
        assertEquals(80f, filter.update(80f, a, 0.5f), 0f);
    }

    /**
     * A window longer than ten inputs: the ring grows the way Unreal's does, and every input still
     * in the window is still counted.
     */
    @Test
    void aLongWindowRemembersEveryInputInIt() {
        BlendAxisFilter filter = new BlendAxisFilter();
        BlendSpace.Axis a = speedAxis(BlendSpace.Smoothing.of(2f, BlendSpace.SmoothingType.AVERAGED));
        filter.update(0f, a, DT);
        for (int i = 0; i < 59; i++) {
            filter.update(0f, a, DT);
        }
        // 60 zeros, then 60 hundreds: all 120 are inside a two-second window
        float out = run(filter, a, 100f, 60);
        assertEquals(50f, out, 0.5f);
    }

    // ---- Wrap Input

    /**
     * ⚠️⚠️⚠️ The report. Straight back is +180 or −180 depending on a rounding error, and while the
     * view turns it flips between them every few frames. On a wrapping axis every type must hold
     * still at straight back; without the fold a stateful one runs off toward 0 on every flip.
     */
    @Test
    void aSignFlipAtTheSeamIsNoMoveAtAllOnAWrappingAxis() {
        for (BlendSpace.SmoothingType type : BlendSpace.SmoothingType.values()) {
            BlendSpace.Axis a = directionAxis(true, BlendSpace.Smoothing.of(0.4f, type));
            BlendAxisFilter filter = new BlendAxisFilter();
            float worst = 0f;
            for (int frame = 0; frame < 240; frame++) {
                float out = filter.update((frame / 3) % 2 == 0 ? 180f : -180f, a, DT);
                worst = Math.max(worst, 180f - Math.abs(a.clampOrWrap(out)));
            }
            assertTrue(worst < 1e-3f, type + " wandered " + worst + "° away from straight back");
        }
    }

    /** The same drive without Wrap Input — the defect, kept as a control on the test above. */
    @Test
    void withoutWrapInputTheSameFlipsDragTheValueAcrossTheAxis() {
        BlendSpace.Axis a = directionAxis(false,
                BlendSpace.Smoothing.of(0.4f, BlendSpace.SmoothingType.EXPONENTIAL));
        BlendAxisFilter filter = new BlendAxisFilter();
        float nearestAhead = 180f;
        for (int frame = 0; frame < 240; frame++) {
            float out = filter.update((frame / 3) % 2 == 0 ? 180f : -180f, a, DT);
            nearestAhead = Math.min(nearestAhead, Math.abs(a.clampOrWrap(out)));
        }
        assertTrue(nearestAhead < 90f, "it should have been dragged well toward ahead, got " + nearestAhead);
    }

    /**
     * A stateful type chases across the seam the short way: from 179 toward −179 it goes up, through
     * 180. (The state itself is carried round to −181, beside the input it is chasing, which is why
     * the check is on where that lands on the axis.)
     */
    @Test
    void aStatefulTypeCrossesTheSeamTheShortWay() {
        BlendSpace.Axis a = directionAxis(true, BlendSpace.Smoothing.of(0.4f, BlendSpace.SmoothingType.SPRING_DAMPER));
        BlendAxisFilter filter = new BlendAxisFilter();
        filter.update(179f, a, DT);
        float onAxis = a.clampOrWrap(filter.update(-179f, a, DT));
        assertTrue(onAxis > 179f, "went to " + onAxis + " rather than up toward 180");
        float settled = run(filter, a, -179f, 120);
        assertEquals(-179f, a.clampOrWrap(settled), 1e-3f, "and settles where it was sent");
    }

    /**
     * A windowed type folds its whole memory with it, so a window that straddles the seam averages
     * to a point beside it rather than to the middle of the axis.
     */
    @Test
    void aWindowedTypeFoldsItsMemoryAcrossTheSeam() {
        BlendSpace.Axis a = directionAxis(true, BlendSpace.Smoothing.of(0.4f, BlendSpace.SmoothingType.AVERAGED));
        BlendAxisFilter filter = new BlendAxisFilter();
        run(filter, a, 170f, 30);
        float out = run(filter, a, -170f, 12);
        float onAxis = a.clampOrWrap(out);
        assertTrue(Math.abs(onAxis) > 170f, "averaged through the seam to " + onAxis + ", not across the axis");
    }
}

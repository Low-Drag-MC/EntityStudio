package com.lowdragmc.entitystudio.gui.editor.clip;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * What the clip editor's viewport does with a clip's extracted travel — Unreal's three
 * {@code ProcessRootMotion} settings ({@code AnimViewportShowCommands.cpp:18-20}).
 *
 * <p>Worth its own file because the failure this whole feature exists to fix was <b>silence</b>:
 * import lifts a clip's horizontal travel into a {@link RootMotionTrack}, the editor previewed with
 * a component that never consumed one, and nothing drew the curve — so a clip that walks across a
 * room and a clip that walks on the spot were the same picture. A mode that quietly resolves to
 * "don't move" would put it straight back, and nothing about the viewport would look wrong.
 *
 * <p>⚠️ That is not hypothetical. The first version of {@code offset} was handed the normalized
 * playhead instead of raw playback time, which made every lap boundary contribute a delta of
 * <i>minus</i> a whole lap; {@link #loopKeepsGoingOverManyLaps} caught it summing to exactly zero.
 */
class RootMotionPreviewTest {

    private static final float EPS = 1e-4f;

    /**
     * A one-second looping clip travelling from x=10 to x=14.
     *
     * <p>⚠️ It starts at 10, not at 0. The importer pins the travel curve at whatever the root
     * joint's first key was, which for a rig authored away from the origin is not the origin — and
     * a mode using the absolute position would agree with one using the offset from the start, if
     * this fixture began at zero.
     */
    private static Clip clip(boolean loop) {
        Track pose = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 0f, 0f, 0f, 0f, 0f
        });
        RootMotionTrack motion = new RootMotionTrack(
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    10f, 0f, 0f, 14f, 0f, 0f
                }),
                1f);
        return new Clip("walk", 1f, loop, new Track[] {pose}, Clip.NO_NOTIFIES, motion);
    }

    private static Vector3f offsetAt(RootMotionPreview.Process mode, float prevRaw, float raw, Vector3f accumulated) {
        return RootMotionPreview.offset(mode, clip(true), prevRaw, raw, accumulated, new Vector3f());
    }

    @Test
    void ignoreLeavesThePreviewAtTheOrigin() {
        Vector3f accumulated = new Vector3f(3f, 0f, 0f); // whatever LOOP had reached
        Vector3f offset = offsetAt(RootMotionPreview.Process.IGNORE, 0f, 0.5f, accumulated);

        assertEquals(0f, offset.x, EPS, "the mesh plays on the spot");
        assertEquals(0f, accumulated.x, EPS, "and the running total is dropped, so switching to Loop walks from here");
    }

    @Test
    void aClipWithNothingExtractedIsTheSameAsIgnore() {
        Clip plain = new Clip(
                "still",
                1f,
                true,
                new Track[] {
                    new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                        0f, 0f, 0f, 0f, 0f, 0f
                    })
                },
                Clip.NO_NOTIFIES,
                null);

        Vector3f offset = RootMotionPreview.offset(
                RootMotionPreview.Process.LOOP, plain, 0f, 0.5f, new Vector3f(), new Vector3f());

        assertEquals(0f, offset.x, EPS, "an unextracted clip has no second half to consume");
    }

    /** Half a second of a 4-unit second is 2 units — measured from the curve's start, not from 0. */
    @Test
    void loopAndResetIsThePositionAtThePlayhead() {
        Vector3f offset = offsetAt(RootMotionPreview.Process.LOOP_AND_RESET, 0f, 0.5f, new Vector3f());

        assertEquals(2f, offset.x, EPS, "2, not 12 — the curve starts at x=10");
    }

    /**
     * ⚠️ The mode's whole name: raw time past the end wraps, so the second lap retraces the first.
     *
     * <p>Asserted through raw time above the duration rather than by resetting the clock, because
     * that is what the component actually feeds it — {@code AnimationComponent.getTime} keeps
     * counting past the duration on a looping clip.
     */
    @Test
    void loopAndResetRetracesTheSamePathEveryLap() {
        Vector3f accumulated = new Vector3f();
        float firstLap = offsetAt(RootMotionPreview.Process.LOOP_AND_RESET, 0f, 0.25f, accumulated).x;
        float secondLap = offsetAt(RootMotionPreview.Process.LOOP_AND_RESET, 1f, 1.25f, accumulated).x;
        float fifthLap = offsetAt(RootMotionPreview.Process.LOOP_AND_RESET, 4f, 4.25f, accumulated).x;

        assertEquals(1f, firstLap, EPS, "a quarter of the way along");
        assertEquals(firstLap, secondLap, EPS, "the next lap is the same place, not four further on");
        assertEquals(firstLap, fifthLap, EPS, "and it never drifts");
    }

    /**
     * Loop accumulates, and a wrapping frame contributes the rest of the lap rather than
     * teleporting backwards.
     *
     * <p>The case that separates "consume continually" from "sample the curve": across the loop
     * point the wrapped positions go 3.6 → 0.4, which as a plain difference is <b>-3.2</b>. The
     * delta actually owed is 0.4 + (4 - 3.6) = 0.8, which is what the lap count adds back.
     */
    @Test
    void loopAccumulatesAcrossLapsInsteadOfSnappingBack() {
        Vector3f accumulated = new Vector3f();
        assertEquals(3.6f, offsetAt(RootMotionPreview.Process.LOOP, 0f, 0.9f, accumulated).x, EPS);

        float afterWrap = offsetAt(RootMotionPreview.Process.LOOP, 0.9f, 1.1f, accumulated).x;

        assertEquals(
                4.4f, afterWrap, EPS, "3.6 plus the 0.8 the wrapping frame owed — not -3.2, and not a reset to 0.4");
        assertTrue(afterWrap > 3.6f, "it kept walking forwards through the loop point");
    }

    /** Several laps keep adding, which is what "the character walks away" means. */
    @Test
    void loopKeepsGoingOverManyLaps() {
        Vector3f accumulated = new Vector3f();
        for (int step = 0; step < 20; step++) { // 20 quarter-seconds = 5 laps of raw time
            offsetAt(RootMotionPreview.Process.LOOP, step * 0.25f, (step + 1) * 0.25f, accumulated);
        }
        assertEquals(20f, accumulated.x, 1e-3f, "five laps of four units");
    }

    /** A non-looping clip runs out rather than lapping, so Loop stops where the curve stops. */
    @Test
    void loopOnAClipThatDoesNotLoopStopsAtTheEnd() {
        Vector3f accumulated = new Vector3f();
        RootMotionPreview.offset(RootMotionPreview.Process.LOOP, clip(false), 0f, 3f, accumulated, new Vector3f());

        assertEquals(4f, accumulated.x, EPS, "one clip's worth of travel and no more");
    }

    /** Switching out of Loop drops the total, so coming back does not jump to a stale position. */
    @Test
    void leavingLoopDropsWhatItHadWalked() {
        Vector3f accumulated = new Vector3f();
        offsetAt(RootMotionPreview.Process.LOOP, 0f, 0.5f, accumulated);
        assertEquals(2f, accumulated.x, EPS);

        offsetAt(RootMotionPreview.Process.LOOP_AND_RESET, 0.5f, 0.5f, accumulated);

        assertEquals(0f, accumulated.x, EPS, "Reset cleared it too, not just Ignore");
        assertEquals(
                1f,
                offsetAt(RootMotionPreview.Process.LOOP, 0.5f, 0.75f, accumulated).x,
                EPS,
                "so Loop resumes from the mesh's current place, one quarter-second on");
    }
}

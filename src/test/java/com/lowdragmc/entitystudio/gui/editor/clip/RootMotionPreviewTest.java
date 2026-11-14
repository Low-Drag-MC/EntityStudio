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
 * What the clip editor's viewport does with a clip's extracted travel — Unreal's three {@code ProcessRootMotion}
 * settings ({@code AnimViewportShowCommands}).
 *
 * <p>The failure this feature exists to fix was silence: import lifts a clip's horizontal travel into a
 * {@link RootMotionTrack}, the editor previewed with a component that never consumed one, and a clip walking across a
 * room looked the same as one walking on the spot. A mode that quietly resolves to "don't move" would put it back with
 * nothing in the viewport looking wrong — as the first version did, handed the normalized playhead instead of
 * raw time, so every lap boundary contributed minus a whole lap ({@link #loopKeepsGoingOverManyLaps} caught it
 * summing to exactly zero).
 */
class RootMotionPreviewTest {

    private static final float EPS = 1e-4f;

    /**
     * A one-second looping clip travelling from x=10 to x=14.
     *
     * <p>It starts at 10, not 0: the importer pins the travel curve at the root joint's first key, which for a rig
     * authored away from the origin is not the origin, and from zero a mode using the absolute position would agree
     * with one using the offset from the start.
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

    /**
     * A one-second looping clip that walks 4 forward (+Z) while turning a quarter to the left, and rises 1 on the way:
     * four laps of it are a square back to where it started.
     */
    private static Clip turningClip() {
        Track pose = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 0f, 0f, 0f, 0f, 0f
        });
        float half = (float) Math.sin(Math.PI / 4);
        RootMotionTrack motion = new RootMotionTrack(
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 0f, 1f, 4f
                }),
                new Track("root", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 1f, 0f, half, 0f, half
                }),
                1f);
        return new Clip("turn", 1f, true, new Track[] {pose}, Clip.NO_NOTIFIES, motion);
    }

    private static Vector3f offsetAt(
            RootMotionPreview.Process mode, float prevRaw, float raw, RootMotionPreview.Placement accumulated) {
        return RootMotionPreview.place(mode, clip(true), prevRaw, raw, accumulated, new RootMotionPreview.Placement())
                .position;
    }

    @Test
    void ignoreLeavesThePreviewAtTheOrigin() {
        var accumulated = new RootMotionPreview.Placement();
        accumulated.position.x = 3f; // whatever LOOP had reached
        Vector3f offset = offsetAt(RootMotionPreview.Process.IGNORE, 0f, 0.5f, accumulated);

        assertEquals(0f, offset.x, EPS, "the mesh plays on the spot");
        assertEquals(
                0f,
                accumulated.position.x,
                EPS,
                "and the running total is dropped, so switching to Loop walks from here");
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

        Vector3f offset = RootMotionPreview.place(
                        RootMotionPreview.Process.LOOP,
                        plain,
                        0f,
                        0.5f,
                        new RootMotionPreview.Placement(),
                        new RootMotionPreview.Placement())
                .position;

        assertEquals(0f, offset.x, EPS, "an unextracted clip has no second half to consume");
    }

    /** Half a second of a 4-unit second is 2 units — measured from the curve's start, not from 0. */
    @Test
    void loopAndResetIsThePositionAtThePlayhead() {
        Vector3f offset =
                offsetAt(RootMotionPreview.Process.LOOP_AND_RESET, 0f, 0.5f, new RootMotionPreview.Placement());

        assertEquals(2f, offset.x, EPS, "2, not 12 — the curve starts at x=10");
    }

    /**
     * The mode's whole name: raw time past the end wraps, so the second lap retraces the first. Asserted through raw
     * time above the duration rather than by resetting the clock, because that is what the component feeds it —
     * {@code AnimationComponent.getTime} keeps counting past the duration on a looping clip.
     */
    @Test
    void loopAndResetRetracesTheSamePathEveryLap() {
        var accumulated = new RootMotionPreview.Placement();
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
     * point the wrapped positions go 3.6 → 0.4, which as a plain difference is -3.2. The
     * delta actually owed is 0.4 + (4 - 3.6) = 0.8, which is what the lap count adds back.
     */
    @Test
    void loopAccumulatesAcrossLapsInsteadOfSnappingBack() {
        var accumulated = new RootMotionPreview.Placement();
        assertEquals(3.6f, offsetAt(RootMotionPreview.Process.LOOP, 0f, 0.9f, accumulated).x, EPS);

        float afterWrap = offsetAt(RootMotionPreview.Process.LOOP, 0.9f, 1.1f, accumulated).x;

        assertEquals(
                4.4f, afterWrap, EPS, "3.6 plus the 0.8 the wrapping frame owed — not -3.2, and not a reset to 0.4");
        assertTrue(afterWrap > 3.6f, "it kept walking forwards through the loop point");
    }

    /** Several laps keep adding, which is what "the character walks away" means. */
    @Test
    void loopKeepsGoingOverManyLaps() {
        var accumulated = new RootMotionPreview.Placement();
        for (int step = 0; step < 20; step++) { // 20 quarter-seconds = 5 laps of raw time
            offsetAt(RootMotionPreview.Process.LOOP, step * 0.25f, (step + 1) * 0.25f, accumulated);
        }
        assertEquals(20f, accumulated.position.x, 1e-3f, "five laps of four units");
    }

    /** A non-looping clip runs out rather than lapping, so Loop stops where the curve stops. */
    @Test
    void loopOnAClipThatDoesNotLoopStopsAtTheEnd() {
        var accumulated = new RootMotionPreview.Placement();
        RootMotionPreview.place(
                RootMotionPreview.Process.LOOP, clip(false), 0f, 3f, accumulated, new RootMotionPreview.Placement());

        assertEquals(4f, accumulated.position.x, EPS, "one clip's worth of travel and no more");
    }

    /** Switching out of Loop drops the total, so coming back does not jump to a stale position. */
    @Test
    void leavingLoopDropsWhatItHadWalked() {
        var accumulated = new RootMotionPreview.Placement();
        offsetAt(RootMotionPreview.Process.LOOP, 0f, 0.5f, accumulated);
        assertEquals(2f, accumulated.position.x, EPS);

        offsetAt(RootMotionPreview.Process.LOOP_AND_RESET, 0.5f, 0.5f, accumulated);

        assertEquals(0f, accumulated.position.x, EPS, "Reset cleared it too, not just Ignore");
        assertEquals(
                1f,
                offsetAt(RootMotionPreview.Process.LOOP, 0.5f, 0.75f, accumulated).x,
                EPS,
                "so Loop resumes from the mesh's current place, one quarter-second on");
    }

    /**
     * Loop walks a turning clip the way a body does (each step in the heading reached so far): four quarter turns are
     * a square, back at the start. Summed in the clip's space instead, every lap goes the same way, four laps 16 ahead.
     */
    @Test
    void loopTurnsEachLapByTheTurnsBeforeIt() {
        Clip clip = turningClip();
        var accumulated = new RootMotionPreview.Placement();
        var placed = new RootMotionPreview.Placement();
        for (int step = 0; step < 8; step++) { // two laps
            RootMotionPreview.place(
                    RootMotionPreview.Process.LOOP, clip, step * 0.25f, (step + 1) * 0.25f, accumulated, placed);
        }
        assertEquals(4f, accumulated.position.x, 1e-3f, "the second lap went sideways, a quarter turn on");
        assertEquals(4f, accumulated.position.z, 1e-3f, "after the first went straight ahead");

        for (int step = 8; step < 16; step++) { // two more
            RootMotionPreview.place(
                    RootMotionPreview.Process.LOOP, clip, step * 0.25f, (step + 1) * 0.25f, accumulated, placed);
        }
        assertEquals(0f, accumulated.position.x, 1e-3f, "four quarter turns close the square");
        assertEquals(0f, accumulated.position.z, 1e-3f, "four quarter turns close the square");
    }

    /**
     * The preview's player already puts the lifted height and heading back on the root joint, so the root object
     * carries only the rest: within a lap nothing, after laps the rise and turn of the laps before. Carrying it all
     * would rise twice as high and turn twice as far.
     */
    @Test
    void theRootCarriesOnlyWhatThePoseDoesNotShow() {
        Clip clip = turningClip();
        var halfway = RootMotionPreview.place(
                RootMotionPreview.Process.LOOP_AND_RESET,
                clip,
                0f,
                0.5f,
                new RootMotionPreview.Placement(),
                new RootMotionPreview.Placement());
        assertEquals(2f, halfway.position.z, 1e-3f, "the travel is the root's");
        assertEquals(0f, halfway.position.y, 1e-3f, "the rise is the pose's");
        assertEquals(0f, halfway.yaw, 1e-3f, "and so is the turn");

        var accumulated = new RootMotionPreview.Placement();
        var placed = new RootMotionPreview.Placement();
        for (int step = 0; step < 5; step++) { // a lap and a quarter
            RootMotionPreview.place(
                    RootMotionPreview.Process.LOOP, clip, step * 0.25f, (step + 1) * 0.25f, accumulated, placed);
        }
        assertEquals((float) (Math.PI / 2), placed.yaw, 1e-3f, "the root holds the finished lap's quarter turn");
        assertEquals(1f, placed.position.y, 1e-3f, "and the finished lap's rise, not the quarter the pose shows");
    }
}

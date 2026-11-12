package com.lowdragmc.entitystudio.core.clip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.TestNotifies;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The one crossing rule — {@link Clip#collectNotifies} — for points and for windows: half-open
 * {@code (prev, cur]} for a point, overlap for a window, laps when looping, exactly-once at the
 * end when not, and "no progress keeps a window open" (Unreal's zero-delta rule).
 */
class ClipNotifyWindowTest {

    private static Clip clip(boolean loop, NotifyEvent... notifies) {
        return new Clip("test", 2f, loop, new Track[0], notifies, null);
    }

    /** {@code name} for a point, {@code name+} while a window is reported, {@code name!} once it reached its end. */
    private static List<String> reported(Clip clip, float prev, float cur) {
        List<String> out = new ArrayList<>();
        clip.collectNotifies(
                prev,
                cur,
                clip.loop(),
                (event, at, reachedEnd) -> out.add(event.label() + (event.isState() ? (reachedEnd ? "!" : "+") : "")));
        return out;
    }

    // ---- points, as before ------------------------------------------------------------------------

    @Test
    void firesPointsInTheHalfOpenInterval() {
        Clip clip = clip(false, TestNotifies.point(0.5f, "a"), TestNotifies.point(1.5f, "b"));
        assertEquals(List.of("a", "b"), reported(clip, 0.4f, 1.6f));
        assertEquals(List.of("b"), reported(clip, 0.5f, 1.5f)); // prev exclusive, cur inclusive
        assertEquals(List.of(), reported(clip, 1.5f, 1.4f)); // backwards off b itself: prev is exclusive that way too
    }

    @Test
    void playingBackwardsCrossesPointsWithPrevExclusiveAndCurInclusive() {
        // Unreal's backward rule (AnimSequenceBase.cpp:449): time < prev && time >= cur
        Clip clip = clip(false, TestNotifies.point(0.5f, "a"), TestNotifies.point(1.5f, "b"));
        assertEquals(List.of("b"), reported(clip, 1.6f, 1.4f));
        assertEquals(List.of("a"), reported(clip, 1.5f, 0.5f)); // b sits on prev: excluded; a on cur: included
        assertEquals(List.of("a", "b"), reported(clip, 1.6f, 0.4f));
    }

    @Test
    void aWindowPlayedBackwardsEndsAtItsStart() {
        Clip clip = clip(false, TestNotifies.state(0.5f, 1.0f, "w")); // [0.5, 1.5)
        assertEquals(List.of("w+"), reported(clip, 1.6f, 1.0f)); // entered from above, still inside
        assertEquals(List.of("w!"), reported(clip, 1.0f, 0.5f)); // cur on its start: reached
        assertEquals(List.of("w!"), reported(clip, 1.6f, 0.4f)); // straight through it
        assertEquals(List.of(), reported(clip, 0.4f, 0.2f)); // below it: nothing
    }

    @Test
    void loopWrapBackwardsFiresHeadThenTail() {
        Clip clip = clip(true, TestNotifies.point(0.5f, "a"), TestNotifies.point(1.8f, "b"));
        // 2.6 -> 1.6 backwards: lap1's a@2.5 is crossed first, then lap0's b@1.8
        assertEquals(List.of("a", "b"), reported(clip, 2.6f, 1.6f));
    }

    @Test
    void aPointAtZeroFiresWithANegativePrev() {
        Clip clip = clip(false, TestNotifies.point(0f, "start"));
        assertEquals(List.of("start"), reported(clip, -1e-4f, 0.1f));
        assertEquals(List.of(), reported(clip, 0f, 0.1f)); // prev==0 excludes t=0
    }

    @Test
    void aPointAtTheDurationFiresExactlyOnceWhenClamped() {
        Clip clip = clip(false, TestNotifies.point(2f, "end"));
        assertEquals(List.of("end"), reported(clip, 1.9f, 2.5f)); // saturates at duration, still fires
        assertEquals(List.of(), reported(clip, 2.5f, 3.0f)); // already past -> never again
    }

    @Test
    void loopWrapFiresTailThenHead() {
        Clip clip = clip(true, TestNotifies.point(0.5f, "a"), TestNotifies.point(1.8f, "b"));
        // (1.6, 2.6]: lap0 tail has b@1.8, lap1 head has a@2.5
        assertEquals(List.of("b", "a"), reported(clip, 1.6f, 2.6f));
    }

    @Test
    void loopMultiLapFiresOncePerLapInOrder() {
        Clip clip = clip(true, TestNotifies.point(0.5f, "a"), TestNotifies.point(1.5f, "b"));
        assertEquals(List.of("a", "b", "a", "b"), reported(clip, 0f, 4.1f));
    }

    @Test
    void loopNoDoubleFireAtExactBoundary() {
        Clip clip = clip(true, TestNotifies.point(0.5f, "a"));
        List<String> all = new ArrayList<>();
        float step = 0.3f;
        float prev = -1e-4f;
        for (float cur = step; cur <= 6.001f; cur += step) {
            all.addAll(reported(clip, prev, cur));
            prev = cur;
        }
        assertEquals(3, all.size(), "got: " + all);
        assertTrue(all.stream().allMatch("a"::equals));
    }

    /** Two at one instant come out in lane order — the clip sorted them that way. */
    @Test
    void notifiesAtOneInstantComeOutInLaneOrder() {
        Clip clip = clip(
                false,
                TestNotifies.point(1f, "second").withTrack(1),
                TestNotifies.point(1f, "first").withTrack(0));
        assertEquals(List.of("first", "second"), reported(clip, 0.9f, 1.1f));
    }

    // ---- windows ------------------------------------------------------------------------------------

    /** Unreal's forward rule: reported when {@code time <= cur && end > prev}. */
    @Test
    void aWindowIsReportedEveryUpdateItOverlaps() {
        Clip clip = clip(false, TestNotifies.state(0.5f, 0.5f, "w")); // [0.5, 1.0)
        assertEquals(List.of(), reported(clip, 0.0f, 0.4f), "before it");
        assertEquals(List.of("w+"), reported(clip, 0.4f, 0.6f), "entering");
        assertEquals(List.of("w+"), reported(clip, 0.6f, 0.8f), "inside");
        assertEquals(List.of("w!"), reported(clip, 0.8f, 1.2f), "leaving: still reported, and it reached its end");
        assertEquals(List.of(), reported(clip, 1.2f, 1.4f), "gone");
    }

    @Test
    void aWindowCrossedInOneStepIsReportedOnceAsReachedEnd() {
        Clip clip = clip(false, TestNotifies.state(0.5f, 0.2f, "w"));
        assertEquals(List.of("w!"), reported(clip, 0.4f, 0.9f));
    }

    /** No progress keeps a window that contains the playhead alive; a point never fires without progress. */
    @Test
    void pausedKeepsAWindowOpenAndFiresNoPoint() {
        Clip clip = clip(false, TestNotifies.state(0.5f, 0.5f, "w"), TestNotifies.point(0.7f, "p"));
        assertEquals(List.of("w+"), reported(clip, 0.7f, 0.7f), "paused inside");
        assertEquals(List.of(), reported(clip, 0.3f, 0.3f), "paused outside");
        // a scrub back is not a pause: it crosses p on the way, exactly as Unreal reports it
        assertEquals(List.of("w+", "p"), reported(clip, 0.9f, 0.7f), "scrubbed back inside");
    }

    @Test
    void aWindowLoopsWithTheClip() {
        Clip clip = clip(true, TestNotifies.state(1.5f, 0.4f, "w")); // [1.5, 1.9) each lap
        assertEquals(List.of("w+"), reported(clip, 1.4f, 1.6f));
        assertEquals(List.of("w!"), reported(clip, 1.6f, 2.1f), "the lap's window closed");
        assertEquals(List.of(), reported(clip, 2.1f, 3.4f));
        assertEquals(List.of("w+"), reported(clip, 3.4f, 3.6f), "and the next lap's opened");
    }

    /** A window that closes after the clip has ended describes something the clip cannot play. */
    @Test
    void aWindowPastTheEndIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> clip(false, TestNotifies.state(1.5f, 1f, "w")));
        assertThrows(IllegalArgumentException.class, () -> clip(false, TestNotifies.point(2.5f, "p")));
    }

    /** {@link #reported}, for the first update after the playhead was put at {@code prev}. */
    private static List<String> reportedPlaced(Clip clip, float prev, float cur) {
        List<String> out = new ArrayList<>();
        clip.collectNotifies(
                prev,
                cur,
                clip.loop(),
                true,
                (event, at, reachedEnd) -> out.add(event.label() + (event.isState() ? (reachedEnd ? "!" : "+") : "")));
        return out;
    }

    /**
     * ⚠️⚠️ <b>Put somewhere, the playhead takes the point sitting there — and not the window that
     * closed there.</b> The crossing used to be widened for this by starting it a hair below the
     * playhead, which took the window too: a montage jumping into a section began and ended, for one
     * step, the window of the section before it.
     */
    @Test
    void aPlacedCrossingTakesThePointWhereItStartsButNotAWindowThatClosedThere() {
        Clip clip = clip(
                false,
                TestNotifies.state(0.2f, 0.3f, "before"),
                TestNotifies.point(0.5f, "here"),
                TestNotifies.state(0.5f, 0.5f, "after"));
        assertEquals(List.of("here", "after+"), reportedPlaced(clip, 0.5f, 0.6f));
        assertEquals(List.of("after+"), reported(clip, 0.5f, 0.6f), "moved there, it had crossed both already");
        assertEquals(List.of("here", "after+"), reportedPlaced(clip, 0.5f, 0.5f), "and put there while paused");
        // backwards the window before is entered where the playhead was put, and so is reported
        assertEquals(List.of("before+", "here"), reportedPlaced(clip, 0.5f, 0.4f));
    }

    /** The lap before a looping clip's start ends on it: its closing window is not reported either. */
    @Test
    void aPlacedCrossingOnALoopTakesThePointAtItsStartOnly() {
        Clip clip = clip(true, TestNotifies.point(0f, "start"), TestNotifies.state(1.5f, 0.5f, "tail"));
        assertEquals(List.of("start"), reportedPlaced(clip, 0f, 0.1f));
        assertEquals(List.of(), reported(clip, 0f, 0.1f));
    }

    /** The at-time handed to the collector is the clip-normalised playhead after the update. */
    @Test
    void theReportedTimeIsTheNormalisedPlayhead() {
        Clip clip = clip(true, TestNotifies.point(0.5f, "a"));
        float[] at = {-1f};
        clip.collectNotifies(2.4f, 2.6f, true, (event, time, reachedEnd) -> at[0] = time);
        assertEquals(0.6f, at[0], 1e-5f);
    }
}

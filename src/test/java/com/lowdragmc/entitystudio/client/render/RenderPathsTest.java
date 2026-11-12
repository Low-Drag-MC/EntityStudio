package com.lowdragmc.entitystudio.client.render;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The render-path tallies — the instrument every later assertion in this refactor hangs off.
 *
 * <p>Worth its own test for a reason that sounds circular and is not: <b>this counter is what proves
 * the other tests are looking at the right thing</b>, and a counter that miscounts produces green
 * runs that mean nothing. This project has shipped a benchmark that measured zero for weeks and a
 * mutation sweep that reported every entry killed because the tool never started; both were silent
 * in exactly this way.
 *
 * <p>No GL here, and none needed — everything below is arithmetic over four ints.
 */
class RenderPathsTest {

    @BeforeEach
    void reset() {
        RenderPaths.resetTotals();
        RenderPaths.endFrame(); // and clear whatever the previous test left mid-frame
        RenderPaths.endFrame();
    }

    /** {@code n} submeshes on one path, the way the batcher records them — one at a time. */
    private static void count(RenderPath path, int n) {
        for (int i = 0; i < n; i++) {
            RenderPaths.count(path);
        }
    }

    @Test
    void aPathIsCountedOnceForEachSubmeshAndOnceForEachDrawCall() {
        RenderPaths.count(RenderPath.VERTEX_SKINNED);
        RenderPaths.count(RenderPath.VERTEX_SKINNED);
        RenderPaths.countDrawCall();

        assertEquals(2, RenderPaths.total(RenderPath.VERTEX_SKINNED));
        assertEquals(
                1,
                RenderPaths.drawCalls(),
                "two submeshes going out in one call is the whole point of batching — collapsing "
                        + "the two numbers would hide the thing they exist to show");
        assertEquals(0, RenderPaths.total(RenderPath.CPU));
    }

    @Test
    void aBatchReportsEverySubmeshItCarried() {
        // ⚠️ The shape production has: the batcher counts the path once per subject as it is
        // QUEUED, and one draw call when the whole group finally goes out. Five hundred to one is
        // the ratio a scenario reads to prove a crowd really batched.
        count(RenderPath.COMPUTE_DEFORMED, 500);
        RenderPaths.countDrawCall();

        assertEquals(500, RenderPaths.total(RenderPath.COMPUTE_DEFORMED));
        assertEquals(1, RenderPaths.drawCalls());
    }

    @Test
    void theFrameTallyIsOfTheFrameThatFinished() {
        count(RenderPath.RIGID, 3);
        assertEquals(
                0,
                RenderPaths.lastFrame(RenderPath.RIGID),
                "nothing is reported for a frame still in progress — a reader half way through one "
                        + "would see a number that is neither this frame's nor the last's");

        RenderPaths.endFrame();
        assertEquals(3, RenderPaths.lastFrame(RenderPath.RIGID));

        RenderPaths.count(RenderPath.RIGID);
        RenderPaths.endFrame();
        assertEquals(
                1,
                RenderPaths.lastFrame(RenderPath.RIGID),
                "the per-frame tally must not accumulate — a frame that drew one is not a frame " + "that drew four");
        assertEquals(
                4,
                RenderPaths.total(RenderPath.RIGID),
                "while the total, which is what a scenario asserts against, does");
    }

    @Test
    void resettingTotalsLeavesTheFrameTallyAlone() {
        count(RenderPath.CPU, 7);
        RenderPaths.endFrame();
        RenderPaths.resetTotals();

        assertEquals(0, RenderPaths.total(RenderPath.CPU));
        assertEquals(
                7,
                RenderPaths.lastFrame(RenderPath.CPU),
                "a scenario starts its totals afresh mid-run; that is not a claim about what the "
                        + "last frame did, and Display Info reads the latter");
    }

    @Test
    void theSummaryNamesOnlyWhatHappened() {
        assertEquals(
                "nothing drawn",
                RenderPaths.summary(),
                "an empty summary has to say so — a blank string in a failure message reads as a "
                        + "missing value rather than as an answer");

        count(RenderPath.CPU, 2);
        RenderPaths.count(RenderPath.RIGID);
        String summary = RenderPaths.summary();

        assertTrue(summary.contains("rigid=1"), summary);
        assertTrue(summary.contains("cpu=2"), summary);
        assertFalse(
                summary.contains("vertex_skinned"),
                "a path nothing took is noise in the one line somebody reads when a check fails");
    }

    @Test
    void everyPathHasItsOwnCounter() {
        for (RenderPath path : RenderPath.values()) {
            RenderPaths.resetTotals();
            RenderPaths.count(path);
            for (RenderPath other : RenderPath.values()) {
                assertEquals(other == path ? 1 : 0, RenderPaths.total(other), "counting " + path + " moved " + other);
            }
        }
    }
}

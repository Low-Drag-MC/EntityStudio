package com.lowdragmc.entitystudio.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * {@link StudioProfiler#watchSpikes}: the frame recorder behind {@code /es spikes}.
 *
 * <p>What is worth pinning is the switch, not the arithmetic: the whole point of the feature is that it is off
 * unless asked and that off is not a cheaper path through the same code.
 */
class StudioProfilerSpikeTest {

    @AfterEach
    void off() {
        StudioProfiler.watchSpikes(0, null);
    }

    /** The default, and the thing a reviewer should be able to check in one line. */
    @Test
    void nothingIsWatchedUntilSomebodyAsks() {
        assertFalse(StudioProfiler.watchingSpikes());
        StudioProfiler.onFrame(3);
        StudioProfiler.onFrame(3);
        assertTrue(StudioProfiler.spikes().isEmpty(), "a frame is not recorded while it is off");
    }

    @Test
    void aFrameOverTheThresholdIsRecordedWithTheWholeFramesWallClock() throws InterruptedException {
        StudioProfiler.watchSpikes(5, null);
        assertTrue(StudioProfiler.watchingSpikes());
        // the first frame only marks the start — there is no previous boundary to measure from
        StudioProfiler.onFrame(2);
        assertTrue(StudioProfiler.spikes().isEmpty(), "one frame is not an interval");

        Thread.sleep(20);
        StudioProfiler.onFrame(2);
        var spikes = StudioProfiler.spikes();
        assertEquals(1, spikes.size());
        var spike = spikes.getFirst();
        assertTrue(spike.wallMs() >= 5, "the frame's own wall clock: " + spike.wallMs());
        // and our share of it, which is the number that says whether to keep looking here at all
        assertTrue(
                spike.ourMs() >= 0 && spike.ourMs() <= spike.wallMs(),
                "our share is part of the frame, not a second measurement: " + spike);
        assertEquals(2, spike.entities());
    }

    @Test
    void aFrameUnderTheThresholdIsNotRecorded() {
        StudioProfiler.watchSpikes(10_000, null);
        StudioProfiler.onFrame(1);
        StudioProfiler.onFrame(1);
        assertTrue(StudioProfiler.spikes().isEmpty());
    }

    /** Turning it off stops the recording and leaves the profiler off with it. */
    @Test
    void turningItOffStopsBoth() throws InterruptedException {
        StudioProfiler.watchSpikes(1, null);
        StudioProfiler.onFrame(1);
        Thread.sleep(5);
        StudioProfiler.onFrame(1);
        assertFalse(StudioProfiler.spikes().isEmpty());

        StudioProfiler.watchSpikes(0, null);
        assertFalse(StudioProfiler.watchingSpikes());
        StudioProfiler.onFrame(1);
        Thread.sleep(5);
        StudioProfiler.onFrame(1);
        assertTrue(StudioProfiler.spikes().isEmpty(), "and the record was cleared with it");
    }
}

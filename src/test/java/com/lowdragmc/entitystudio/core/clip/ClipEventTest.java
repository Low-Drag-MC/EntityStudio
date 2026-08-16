package com.lowdragmc.entitystudio.core.clip;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Event semantics: half-open (prev, cur], loop wrap laps, exactly-once at duration (05 §3). */
class ClipEventTest {

    private static Clip clip(boolean loop, ClipEvent... events) {
        return new Clip("test", 2f, loop, new Track[0], events, null);
    }

    private static List<String> fired(Clip clip, float prev, float cur) {
        List<String> ids = new ArrayList<>();
        clip.collectEvents(prev, cur, e -> ids.add(e.id()));
        return ids;
    }

    @Test
    void firesEventsInHalfOpenInterval() {
        Clip clip = clip(false, new ClipEvent(0.5f, "a", ""), new ClipEvent(1.5f, "b", ""));
        assertEquals(List.of("a", "b"), fired(clip, 0.4f, 1.6f));
        assertEquals(List.of("b"), fired(clip, 0.5f, 1.5f));   // prev exclusive, cur inclusive
        assertEquals(List.of(), fired(clip, 1.5f, 1.4f));      // reverse -> nothing
    }

    @Test
    void startEventFiresWithNegativePrev() {
        Clip clip = clip(false, new ClipEvent(0f, "start", ""));
        assertEquals(List.of("start"), fired(clip, -1e-4f, 0.1f));
        assertEquals(List.of(), fired(clip, 0f, 0.1f));        // prev==0 excludes t=0
    }

    @Test
    void durationEventFiresExactlyOnceWhenClamped() {
        Clip clip = clip(false, new ClipEvent(2f, "end", ""));
        assertEquals(List.of("end"), fired(clip, 1.9f, 2.5f)); // saturates at duration, still fires
        assertEquals(List.of(), fired(clip, 2.5f, 3.0f));      // already past -> never again
    }

    @Test
    void loopWrapFiresTailThenHead() {
        Clip clip = clip(true, new ClipEvent(0.5f, "a", ""), new ClipEvent(1.8f, "b", ""));
        // (1.6, 2.6]: lap0 tail has b@1.8, lap1 head has a@2.5
        assertEquals(List.of("b", "a"), fired(clip, 1.6f, 2.6f));
    }

    @Test
    void loopMultiLapFiresOncePerLapInOrder() {
        Clip clip = clip(true, new ClipEvent(0.5f, "a", ""), new ClipEvent(1.5f, "b", ""));
        // (0, 4.1]: laps 0,1 full (a,b each), lap2 up to 0.1 (nothing)
        assertEquals(List.of("a", "b", "a", "b"), fired(clip, 0f, 4.1f));
    }

    @Test
    void loopNoDoubleFireAtExactBoundary() {
        Clip clip = clip(true, new ClipEvent(0.5f, "a", ""));
        List<String> all = new ArrayList<>();
        float step = 0.3f;
        float prev = -1e-4f;
        for (float cur = step; cur <= 6.001f; cur += step) {
            clip.collectEvents(prev, cur, e -> all.add(e.id()));
            prev = cur;
        }
        // 3 full laps in 6 seconds -> exactly 3 fires
        assertEquals(3, all.size(), "got: " + all);
        assertTrue(all.stream().allMatch("a"::equals));
    }
}

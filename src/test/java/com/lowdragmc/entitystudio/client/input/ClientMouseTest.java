package com.lowdragmc.entitystudio.client.input;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The one frame's worth of mouse the wrap takes, and the two rules it is held under. Read by one line
 * ({@code ClientKeys.axis}) and written by one ({@code MouseHandlerMixin}), so both rules hold by convention until
 * they quietly do not; neither failure throws — a camera that turns slightly too far, or occasionally not at all.
 */
class ClientMouseTest {

    @BeforeEach
    @AfterEach
    void empty() {
        ClientMouse.clear();
    }

    /**
     * Two offers in one frame compose; they do not replace. {@code turnPlayer} usually runs at most once between two
     * clears, so assignment would be correct only by an invariant nothing enforces. The common second call carries
     * zero (vanilla's own pass, accumulators already spent), and under assignment that zero erases a real movement: a
     * camera that skips the odd frame.
     */
    @Test
    void whatArrivesTwiceInOneFrameAddsUp() {
        ClientMouse.offer(3.0, -1.0);
        ClientMouse.offer(0.0, 0.0);
        assertEquals(3f, ClientMouse.x(), 1e-6f, "a zero offer erased a real one");
        assertEquals(-1f, ClientMouse.y(), 1e-6f);

        ClientMouse.offer(2.0, 0.5);
        assertEquals(5f, ClientMouse.x(), 1e-6f);
        assertEquals(-0.5f, ClientMouse.y(), 1e-6f);
    }

    /**
     * Consumed, not sampled: the frame pass reads it once and clears it, so a frame in which nothing evaluated does
     * not count the previous frame's motion twice — the rule vanilla applies to {@code accumulatedDX}, zeroed every
     * frame whether or not anybody used it.
     */
    @Test
    void aFrameStartsWithNothingHeldOverFromTheLast() {
        ClientMouse.offer(7.0, 7.0);
        ClientMouse.clear();
        assertEquals(0f, ClientMouse.x(), 1e-6f);
        assertEquals(0f, ClientMouse.y(), 1e-6f);

        ClientMouse.offer(1.0, 0.0);
        assertEquals(1f, ClientMouse.x(), 1e-6f, "and the next frame starts from that zero");
    }
}

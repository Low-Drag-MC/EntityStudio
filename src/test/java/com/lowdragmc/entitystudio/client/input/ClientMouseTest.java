package com.lowdragmc.entitystudio.client.input;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * <b>The one frame's worth of mouse the wrap takes, and the two rules it is held under.</b>
 *
 * <p>Tiny, and worth having anyway: this class is read by exactly one line
 * ({@code ClientKeys.axis}) and written by exactly one ({@code MouseHandlerMixin}), so both of its
 * rules are the kind that hold by convention until they quietly do not. Neither failure throws —
 * one is a camera that turns slightly too far and one is a camera that occasionally does not turn
 * at all.
 */
class ClientMouseTest {

    @BeforeEach
    @AfterEach
    void empty() {
        ClientMouse.clear();
    }

    /**
     * ⚠️ <b>Two offers in one frame compose; they do not replace.</b>
     *
     * <p>In practice {@code turnPlayer} runs at most once between two clears, so assignment and
     * addition are the same thing — and that is precisely why assignment is the dangerous one: it
     * is correct only because of an invariant nothing states or enforces. The common second call
     * carries <b>zero</b> (vanilla's own pass, with the accumulators already spent), and under
     * assignment a zero erases a real movement. The symptom is a camera that skips the odd frame.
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
     * ⚠️ <b>Consumed, not sampled.</b> The frame pass reads it once and clears it. A frame in which
     * nothing evaluated must not let the previous frame's motion be counted a second time — which
     * is the same rule vanilla applies to {@code accumulatedDX}, zeroed at the end of every frame
     * whether or not anybody used it.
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

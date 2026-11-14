package com.lowdragmc.entitystudio.client.input;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The camera's turn as a look input: the difference between two frames' angles, and nothing across two worlds. */
class ClientLookDeltaTest {

    @BeforeEach
    @AfterEach
    void forget() {
        ClientLookDelta.reset();
    }

    @Test
    void aFrameReportsHowFarTheCameraTurnedSinceTheLast() {
        ClientLookDelta.measure(10f, 0f);
        assertEquals(0f, ClientLookDelta.yaw(), 1e-6f, "the first frame has nothing to measure from");

        ClientLookDelta.measure(30f, 5f);
        assertEquals(20f, ClientLookDelta.yaw(), 1e-6f);
        assertEquals(5f, ClientLookDelta.pitch(), 1e-6f);

        ClientLookDelta.measure(-170f, 5f);
        assertEquals(160f, ClientLookDelta.yaw(), 1e-4f, "across ±180 the short way round");
    }

    /**
     * Leaving a world forgets the last angles: the next world's player looks wherever it spawned, and the difference
     * from where the last one was looking is not the mouse.
     */
    @Test
    void theFirstFrameOfTheNextWorldIsNotATurn() {
        ClientLookDelta.measure(10f, 0f);
        ClientLookDelta.measure(30f, 5f);

        ClientLookDelta.reset();
        assertEquals(0f, ClientLookDelta.yaw(), 1e-6f);
        assertEquals(0f, ClientLookDelta.pitch(), 1e-6f);

        ClientLookDelta.measure(170f, -40f);
        assertEquals(0f, ClientLookDelta.yaw(), 1e-6f, "the previous world's facing counted as a look input");
        assertEquals(0f, ClientLookDelta.pitch(), 1e-6f);
    }
}

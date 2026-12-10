package com.lowdragmc.entitystudio.client.render;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/**
 * The sizing of buffers filled afresh every frame: a busy moment must not leave its peak allocated for the rest of the
 * session, and an ordinary one must not reallocate every frame.
 */
class ScratchCapacityTest {

    private static void frames(ScratchCapacity room, int frames, int asking) {
        for (int i = 0; i < frames; i++) {
            if (asking > 0) {
                room.request(asking);
            }
            room.endFrame();
        }
    }

    @Test
    void growsAtOnceToAPowerOfTwoNoSmallerThanTheMinimum() {
        ScratchCapacity room = new ScratchCapacity(1024);
        assertTrue(room.request(10));
        assertEquals(1024, room.capacity());
        assertFalse(room.request(1000), "what fits is no reallocation");
        assertTrue(room.request(1500));
        assertEquals(2048, room.capacity());
        assertFalse(room.request(0), "nothing asked is not a size");
        assertEquals(2048, room.capacity());
    }

    @Test
    void aSteadyFrameNeverReallocates() {
        ScratchCapacity room = new ScratchCapacity(1024);
        room.request(3000);
        for (int i = 0; i < ScratchCapacity.KEEP_FRAMES * 10; i++) {
            assertFalse(room.request(3000));
            assertFalse(room.endFrame(), "frame " + i);
        }
        assertEquals(4096, room.capacity());
    }

    @Test
    void aPeakIsGivenBackOnceUnneededForKeepFrames() {
        ScratchCapacity room = new ScratchCapacity(1024);
        room.request(100_000);
        room.endFrame();
        assertEquals(131_072, room.capacity());

        frames(room, ScratchCapacity.KEEP_FRAMES - 1, 3000);
        assertEquals(131_072, room.capacity(), "not yet: a size goes after it is unneeded for that long");
        room.request(3000);
        assertTrue(room.endFrame());
        assertEquals(4096, room.capacity(), "back to what the frames since asked, as a power of two");
    }

    @Test
    void theLargestAskedSinceIsWhatItKeeps() {
        ScratchCapacity room = new ScratchCapacity(1024);
        room.request(100_000);
        room.endFrame();
        room.request(20_000);
        frames(room, ScratchCapacity.KEEP_FRAMES, 3000);
        assertEquals(
                32_768,
                room.capacity(),
                "a frame that asked for 20000 in the window is still in it: cutting under that would"
                        + " reallocate the next time such a frame comes");
    }

    @Test
    void askingForTheWholeOfItKeepsIt() {
        ScratchCapacity room = new ScratchCapacity(1024);
        room.request(100_000);
        for (int i = 0; i < ScratchCapacity.KEEP_FRAMES * 3; i++) {
            room.request(i % ScratchCapacity.KEEP_FRAMES == 0 ? 100_000 : 10);
            assertFalse(room.endFrame(), "frame " + i);
        }
        assertEquals(131_072, room.capacity());
    }

    @Test
    void nothingAskedForLetsItGo() {
        ScratchCapacity room = new ScratchCapacity(1024);
        room.request(5000);
        frames(room, ScratchCapacity.KEEP_FRAMES, 0);
        assertEquals(8192, room.capacity());
        assertTrue(room.endFrame());
        assertEquals(0, room.capacity(), "a buffer nobody fills any more holds nothing");
        assertFalse(room.endFrame(), "and stays let go without saying so again");

        assertTrue(room.request(10), "asked again, it is made again");
        assertEquals(1024, room.capacity());
    }

    @Test
    void resetForgetsTheSize() {
        ScratchCapacity room = new ScratchCapacity(1024);
        room.request(5000);
        room.reset();
        assertEquals(0, room.capacity());
        assertTrue(room.request(5000));
    }
}

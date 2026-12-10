package com.lowdragmc.entitystudio.client.render.deform;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/**
 * The pool's bookkeeping, which is where a deformation pipeline quietly stops working.
 *
 * <p>A renderer that allocates badly draws right until some number of subjects have come and gone, then starts
 * refusing to deform, and characters look slightly cheaper than they used to. No screenshot shows that, so it is
 * pinned here, where it is integer arithmetic.
 */
class DeformAllocatorTest {

    @Test
    void allocationsAreContiguousAndAccountedFor() {
        DeformAllocator pool = new DeformAllocator(100);

        assertEquals(0, pool.allocate(30));
        assertEquals(30, pool.allocate(20));
        assertEquals(50, pool.used());
        assertEquals(50, pool.largestFree());
    }

    @Test
    void aPoolWithNoRoomSaysSoRatherThanOverlapping() {
        DeformAllocator pool = new DeformAllocator(10);

        assertEquals(0, pool.allocate(10));
        assertEquals(
                -1,
                pool.allocate(1),
                "handing out an offset past the end would deform into somebody else's vertices, or "
                        + "past the buffer — the caller's answer to -1 is to draw it the other way");
        assertEquals(10, pool.used());
    }

    @Test
    void freeingMergesWithBothNeighbours() {
        DeformAllocator pool = new DeformAllocator(90);
        int a = pool.allocate(30);
        int b = pool.allocate(30);
        int c = pool.allocate(30);
        assertEquals(0, pool.largestFree());

        pool.free(a, 30);
        pool.free(c, 30);
        assertEquals(2, pool.fragments());
        assertEquals(30, pool.largestFree());

        pool.free(b, 30);
        assertEquals(
                1,
                pool.fragments(),
                "⚠️ without coalescing, a pool that has held a hundred subjects is a hundred "
                        + "fragments none of which fits a mesh, while reporting itself free");
        assertEquals(90, pool.largestFree());
        assertEquals(0, pool.used());
    }

    @Test
    void aFreedStretchIsHandedOutAgain() {
        DeformAllocator pool = new DeformAllocator(100);
        pool.allocate(40);
        int middle = pool.allocate(20);
        pool.allocate(40);

        pool.free(middle, 20);
        assertEquals(
                middle,
                pool.allocate(20),
                "first fit reuses the gap a departing subject left, which is the case that actually "
                        + "happens: entities of one kind come and go and ask for the same size");
    }

    @Test
    void churnDoesNotLoseSpace() {
        DeformAllocator pool = new DeformAllocator(1000);
        // a hundred subjects arriving and leaving in a different order than they arrived
        int[] offsets = new int[10];
        for (int round = 0; round < 20; round++) {
            for (int i = 0; i < offsets.length; i++) {
                offsets[i] = pool.allocate(100);
                assertTrue(offsets[i] >= 0, "round " + round + " ran out at subject " + i);
            }
            for (int i = offsets.length - 1; i >= 0; i--) {
                pool.free(offsets[i], 100);
            }
        }
        assertEquals(0, pool.used());
        assertEquals(1, pool.fragments());
        assertEquals(
                1000,
                pool.largestFree(),
                "twenty rounds of arrive-and-leave has to end where it started; anything else is a "
                        + "leak that only shows up after a long session");
    }

    @Test
    void fragmentationIsReportedByWhatWouldFitRatherThanByWhatIsFree() {
        DeformAllocator pool = new DeformAllocator(100);
        int a = pool.allocate(20);
        pool.allocate(20);
        int c = pool.allocate(20);
        pool.allocate(20);
        pool.free(a, 20);
        pool.free(c, 20);

        assertEquals(60, pool.capacity() - pool.used(), "sixty free");
        assertEquals(
                20,
                pool.largestFree(),
                "and nothing bigger than twenty will fit — which is why a caller asks this and not "
                        + "how much is free");
        assertEquals(
                -1,
                pool.allocate(30),
                "⚠️ and asking for thirty is refused rather than handed the first gap. A mutation "
                        + "that skipped the size check survived every other test here: they all ran "
                        + "the pool empty first, where there is no gap to hand out wrongly");
        assertEquals(a, pool.allocate(20), "while something that does fit still gets the first gap that holds it");
    }

    @Test
    void resettingInvalidatesEverything() {
        DeformAllocator pool = new DeformAllocator(50);
        pool.allocate(50);
        pool.reset(80);

        assertEquals(0, pool.used());
        assertEquals(80, pool.capacity());
        assertEquals(
                0,
                pool.allocate(80),
                "growing the pool starts it empty, which is free: every slot's contents are "
                        + "regenerated by the next dispatch anyway");
    }

    @Test
    void nonsensicalRequestsAreRefusedRatherThanCorrupting() {
        DeformAllocator pool = new DeformAllocator(10);
        assertEquals(-1, pool.allocate(0));
        assertEquals(-1, pool.allocate(-5));
        pool.free(-1, 5);
        pool.free(0, 0);
        assertEquals(0, pool.used(), "a refused request must not move the accounting");
        assertEquals(10, pool.largestFree());
    }

    /**
     * Growing in the middle of a frame keeps every stretch where it is: subjects already queued, or skipped because
     * their vertices were already there, go on reading and writing their own offsets in the bigger pool, and the new
     * room is all at the end, joined to whatever was free there.
     */
    @Test
    void growingKeepsEveryStretchWhereItIs() {
        DeformAllocator pool = new DeformAllocator(100);
        int a = pool.allocate(40);
        int b = pool.allocate(40);
        pool.free(a, 40);
        assertEquals(40, pool.largestFree());

        pool.extend(300);
        assertEquals(300, pool.capacity());
        assertEquals(40, pool.used(), "nothing was let go");
        assertEquals(2, pool.fragments(), "the old tail and the new room are one stretch");
        assertEquals(220, pool.largestFree());
        int c = pool.allocate(200);
        assertTrue(c >= b + 40, "the new stretch is past the one still held: " + c);
        assertEquals(0, pool.allocate(40), "and the hole before it is still there to fill");

        pool.extend(250);
        assertEquals(300, pool.capacity(), "never shrinks");
    }

    @Test
    void theHighWaterMarkIsWhereTheLastStretchEnds() {
        DeformAllocator pool = new DeformAllocator(100);
        assertEquals(0, pool.highWater());
        int a = pool.allocate(30);
        int b = pool.allocate(30);
        assertEquals(60, pool.highWater());

        pool.free(a, 30);
        assertEquals(60, pool.highWater(), "a hole below a held stretch does not lower it");
        pool.free(b, 30);
        assertEquals(0, pool.highWater());

        pool.allocate(100);
        assertEquals(100, pool.highWater(), "a full pool has no free tail");
    }

    /**
     * Shrinking cuts free room off the end and nothing else: a subject skipped because its vertices were already
     * there goes on reading its own offset, so no stretch may move.
     */
    @Test
    void shrinkingKeepsEveryStretchWhereItIs() {
        DeformAllocator pool = new DeformAllocator(1000);
        int a = pool.allocate(100);
        int b = pool.allocate(100);
        pool.allocate(100);
        int d = pool.allocate(100);
        pool.free(a, 100);
        pool.free(d, 100);

        pool.shrink(250);
        assertEquals(300, pool.capacity(), "never under the high-water mark");
        assertEquals(200, pool.used());
        assertEquals(1, pool.fragments(), "the hole at the start stays; the tail is gone");
        assertEquals(-1, pool.allocate(101), "nothing past the end is handed out");
        assertEquals(a, pool.allocate(100));

        pool.free(b, 100);
        pool.shrink(0);
        assertEquals(300, pool.capacity(), "the last stretch still holds it there");
    }

    @Test
    void aShrinkThatLeavesSomeTailFreeJoinsTheNextGrowth() {
        DeformAllocator pool = new DeformAllocator(400);
        pool.allocate(100);
        pool.shrink(150);
        assertEquals(150, pool.capacity());
        assertEquals(50, pool.largestFree());
        pool.extend(500);
        assertEquals(1, pool.fragments(), "the tail kept and the room added are one stretch");
        assertEquals(400, pool.largestFree());
        assertEquals(100, pool.used());
    }

    @Test
    void theShrinkTargetIsAPowerOfTwoOverTheHighWaterMarkOnceThatIsHalfOrLess() {
        DeformAllocator pool = new DeformAllocator(1 << 20);
        assertEquals(0, pool.shrinkTarget(1 << 16), "nothing held: let it all go");

        int a = pool.allocate(600_000);
        assertEquals(-1, pool.shrinkTarget(1 << 16), "1048576 is not half of 1048576: kept");
        pool.free(a, 600_000);
        pool.allocate(200_000);
        assertEquals(262_144, pool.shrinkTarget(1 << 16));
        pool.shrink(262_144);
        assertEquals(262_144, pool.capacity());
        assertEquals(-1, pool.shrinkTarget(1 << 16), "and once there it stays");

        DeformAllocator small = new DeformAllocator(1 << 20);
        small.allocate(10);
        assertEquals(1 << 16, small.shrinkTarget(1 << 16), "never under the minimum while anything is held");

        DeformAllocator half = new DeformAllocator(1 << 20);
        half.allocate(300_000);
        assertEquals(524_288, half.shrinkTarget(1 << 16), "exactly half is half or less");

        DeformAllocator budgeted = new DeformAllocator(1_290_555);
        budgeted.allocate(600_000);
        assertEquals(
                -1,
                budgeted.shrinkTarget(1 << 16),
                "a pool the budget stopped short of a power of two shrinks only when that halves it");
        assertEquals(-1, new DeformAllocator(0).shrinkTarget(1 << 16), "an empty pool has nothing to give");
    }

    @Test
    void growingWithAHoleBelowAHeldStretchMakesRoomPastIt() {
        DeformAllocator pool = new DeformAllocator(1 << 16);
        int below = pool.allocate(4_000);
        pool.allocate(56_000);
        pool.free(below, 4_000);
        assertEquals(60_000, pool.highWater());

        int target = pool.growTarget(75_000, 1 << 16, Integer.MAX_VALUE);
        assertEquals(135_000, target, "sized from where the held stretch ends, not from what is in use");
        pool.extend(target);
        assertEquals(60_000, pool.allocate(75_000));
        assertEquals(-1, pool.shrinkTarget(1 << 16), "what was grown for is not cut back the same frame");
    }

    @Test
    void growTargetDoublesWithinItsBoundsAndSaysWhenGrowingCannotHelp() {
        DeformAllocator empty = new DeformAllocator(0);
        assertEquals(1 << 16, empty.growTarget(10, 1 << 16, Integer.MAX_VALUE), "never under the minimum");

        DeformAllocator pool = new DeformAllocator(1 << 16);
        pool.allocate(60_000);
        assertEquals(-1, pool.growTarget(5_000, 1 << 16, Integer.MAX_VALUE), "it fits already");
        assertEquals(1 << 17, pool.growTarget(10_000, 1 << 16, Integer.MAX_VALUE), "doubled");
        assertEquals(80_000, pool.growTarget(10_000, 1 << 16, 80_000), "up to the limit");
        assertEquals(
                -1,
                pool.growTarget(30_000, 1 << 16, 80_000),
                "growing to the limit would still not fit it: turned away rather than grown for nothing");
        assertEquals(-1, pool.growTarget(10_000, 1 << 16, 50_000), "a limit lowered under the pool never shrinks it");
    }

    @Test
    void powersOfTwo() {
        assertEquals(1, DeformAllocator.ceilPowerOfTwo(1));
        assertEquals(2, DeformAllocator.ceilPowerOfTwo(2));
        assertEquals(4, DeformAllocator.ceilPowerOfTwo(3));
        assertEquals(65_536, DeformAllocator.ceilPowerOfTwo(65_536));
        assertEquals(131_072, DeformAllocator.ceilPowerOfTwo(65_537));
    }
}

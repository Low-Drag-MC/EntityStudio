package com.lowdragmc.entitystudio.client.render.light;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/** What {@link LightCache} keeps, reads again and lets go, against a level of hand-made layers. */
class LightCacheTest {

    /** 2³ bricks to start, 4³ at most, eight sections read a frame, four checked. */
    private static LightCache cache() {
        LightCache cache = new LightCache(2, 4, 8, 4);
        cache.place(0, 0, 0, 8, 4);
        return cache;
    }

    private static void ask(LightCache cache, Level level, int frame, long now, int sx, int sy, int sz) {
        cache.beginFrame(frame, level);
        askAgain(cache, level, now, sx, sy, sz);
    }

    /** Well inside the section: a block and a half out on every side still is. */
    private static void askAgain(LightCache cache, Level level, long now, int sx, int sy, int sz) {
        cache.require(level, now, sx * 16 + 2, sy * 16 + 2, sz * 16 + 2, sx * 16 + 14, sy * 16 + 14, sz * 16 + 14);
    }

    /** The block light kept for the middle of a section, -1 where nothing is. */
    private static int blockLight(LightCache cache, int sx, int sy, int sz) {
        int cell = cache.window.cell(sx * 16 + 8, sy * 16 + 8, sz * 16 + 8);
        return cell < 0 ? -1 : LightBricks.block(cell);
    }

    private static int skyLight(LightCache cache, int sx, int sy, int sz) {
        int cell = cache.window.cell(sx * 16 + 8, sy * 16 + 8, sz * 16 + 8);
        return cell < 0 ? -1 : LightBricks.sky(cell);
    }

    private static IntArrayList drain(LightCache cache) {
        IntArrayList sent = new IntArrayList();
        cache.drainPending(sent::add);
        return sent;
    }

    @Test
    void aSectionAskedForIsReadAndFoundThroughItsPage() {
        Level level = new Level();
        level.block(1, 1, 1, 9);
        LightCache cache = cache();
        ask(cache, level, 1, 0, 1, 1, 1);
        assertEquals(1, cache.kept());
        assertEquals(8, cache.capacity(), "the first pool, made when something is first kept");
        assertEquals(9, blockLight(cache, 1, 1, 1));
        assertEquals(15, skyLight(cache, 1, 1, 1), "open sky: nothing above stores any");
        assertEquals(1, drain(cache).size());
        assertTrue(cache.pagesDirty());
    }

    @Test
    void aFrameReadsNoMoreThanItsBudgetAndTheRestInTheNext() {
        Level level = new Level();
        LightCache cache = cache();
        // 3 x 1 x 4 = 12 sections
        cache.beginFrame(1, level);
        cache.require(level, 0, 2, 2, 2, 46, 14, 62);
        assertEquals(8, cache.kept());
        cache.beginFrame(2, level);
        assertEquals(8, cache.loadsLastFrame());
        cache.require(level, 0, 2, 2, 2, 46, 14, 62);
        assertEquals(12, cache.kept());
        cache.beginFrame(3, level);
        assertEquals(4, cache.loadsLastFrame());
    }

    @Test
    void aSectionAskedForTwiceInAFrameIsReadOnce() {
        Level level = new Level();
        LightCache cache = cache();
        ask(cache, level, 1, 0, 0, 0, 0);
        askAgain(cache, level, 0, 0, 0, 0);
        assertEquals(1, drain(cache).size());
        cache.beginFrame(2, level);
        assertEquals(1, cache.loadsLastFrame());
    }

    @Test
    void aChangedLayerIsReadAgainAtTheNextFramesStart() {
        Level level = new Level();
        level.block(0, 0, 0, 3);
        LightCache cache = cache();
        ask(cache, level, 1, 0, 0, 0, 0);
        ask(cache, level, 2, 0, 0, 0, 0);
        drain(cache);
        cache.clean();
        level.block(0, 0, 0, 12);
        cache.beginFrame(3, level);
        assertEquals(12, blockLight(cache, 0, 0, 0), "read again before anything is drawn");
        assertEquals(1, drain(cache).size(), "and sent again");
        assertFalse(cache.pagesDirty(), "into the same brick: its page stands");
        cache.beginFrame(4, level);
        assertEquals(1, cache.reloadsLastFrame());
    }

    @Test
    void anUnchangedLayerIsNotReadAgain() {
        Level level = new Level();
        level.block(0, 0, 0, 3);
        LightCache cache = cache();
        ask(cache, level, 1, 0, 0, 0, 0);
        drain(cache);
        for (int frame = 2; frame < 6; frame++) {
            ask(cache, level, frame, 0, 0, 0, 0);
        }
        cache.beginFrame(6, level);
        assertEquals(0, cache.reloadsLastFrame());
        assertTrue(drain(cache).isEmpty());
    }

    @Test
    void aSectionNotAskedForAWhileIsCheckedWhenAskedAgain() {
        Level level = new Level();
        level.block(0, 0, 0, 3);
        LightCache cache = cache();
        ask(cache, level, 1, 0, 0, 0, 0);
        level.block(0, 0, 0, 10);
        cache.beginFrame(5, level);
        assertEquals(3, blockLight(cache, 0, 0, 0), "not among the last frame's, so not checked yet");
        assertEquals(0, cache.loadsLastFrame(), "the frame before had nothing asked");
        askAgain(cache, level, 0, 0, 0, 0);
        assertEquals(10, blockLight(cache, 0, 0, 0));
    }

    @Test
    void sectionsAskedForAgainAfterAWhileAreCheckedWithinTheFramesBudget() {
        Level level = new Level();
        for (int x = 0; x < 8; x++) {
            level.block(x, 0, 0, 1);
        }
        // four checked a frame
        LightCache cache = new LightCache(2, 4, 64, 4);
        cache.place(0, 0, 0, 8, 4);
        cache.beginFrame(1, level);
        cache.require(level, 0, 2, 2, 2, 126, 14, 14);
        for (int x = 0; x < 8; x++) {
            level.block(x, 0, 0, 9);
        }
        cache.beginFrame(5, level);
        cache.require(level, 0, 2, 2, 2, 126, 14, 14);
        assertEquals(4, sectionsLit(cache, 9), "no more than the budget at once");
        for (int frame = 6; frame < 8; frame++) {
            cache.beginFrame(frame, level);
            cache.require(level, 0, 2, 2, 2, 126, 14, 14);
        }
        assertEquals(8, sectionsLit(cache, 9), "the rest in the frames after");
    }

    private static int sectionsLit(LightCache cache, int light) {
        int n = 0;
        for (int x = 0; x < 8; x++) {
            if (blockLight(cache, x, 0, 0) == light) {
                n++;
            }
        }
        return n;
    }

    @Test
    void skyBorrowedFromAboveIsWatchedThroughThatSection() {
        Level level = new Level();
        level.sky(0, 3, 0, 7);
        LightCache cache = cache();
        ask(cache, level, 1, 0, 0, 1, 0);
        assertEquals(7, skyLight(cache, 0, 1, 0), "the bottom layer of the nearest section above that stores any");
        ask(cache, level, 2, 0, 0, 1, 0);
        level.sky(0, 3, 0, 4);
        ask(cache, level, 3, 0, 0, 1, 0);
        assertEquals(4, skyLight(cache, 0, 1, 0));
        level.sky(0, 2, 0, 11);
        ask(cache, level, 4, 0, 0, 1, 0);
        assertEquals(11, skyLight(cache, 0, 1, 0), "a nearer section above starting to store some");
    }

    @Test
    void aDimensionWithoutSkyIsDarkUnderTheSky() {
        Level level = new Level();
        level.hasSky = false;
        LightCache cache = cache();
        ask(cache, level, 1, 0, 0, 0, 0);
        assertEquals(0, skyLight(cache, 0, 0, 0));
    }

    @Test
    void thePoolGrowsWhenFullKeepingWhatItHolds() {
        Level level = new Level();
        for (int i = 0; i < 12; i++) {
            level.block(i % 6, 0, i / 6, i + 1);
        }
        LightCache cache = cache();
        cache.beginFrame(1, level);
        cache.require(level, 0, 2, 2, 2, 94, 14, 30);
        cache.beginFrame(2, level);
        cache.require(level, 0, 2, 2, 2, 94, 14, 30);
        assertEquals(12, cache.kept());
        assertEquals(64, cache.capacity());
        for (int i = 0; i < 12; i++) {
            assertEquals(i + 1, blockLight(cache, i % 6, 0, i / 6), "section " + i);
        }
    }

    @Test
    void sectionsNotAskedForInTheIdleTimeAreLetGoAndTheirBricksTakenAgain() {
        Level level = new Level();
        level.block(0, 0, 0, 5);
        level.block(1, 0, 0, 6);
        level.block(2, 0, 0, 7);
        LightCache cache = cache();
        ask(cache, level, 1, 0, 0, 0, 0);
        askAgain(cache, level, 0, 1, 0, 0);
        ask(cache, level, 2, 5_000, 0, 0, 0);
        cache.clean();
        cache.maintain(10_000, 10_000);
        assertEquals(1, cache.kept());
        assertEquals(5, blockLight(cache, 0, 0, 0), "asked for since");
        assertEquals(-1, blockLight(cache, 1, 0, 0));
        assertTrue(cache.pagesDirty(), "its page cleared, to be sent");
        short page = cache.window.pages[cache.window.page(0, 0, 0)];
        ask(cache, level, 3, 10_000, 2, 0, 0);
        assertEquals(7, blockLight(cache, 2, 0, 0));
        assertEquals(8, cache.capacity(), "in the brick let go, not a new one");
        assertEquals(page + 1, cache.window.pages[cache.window.page(2, 0, 0)]);
    }

    @Test
    void whatIsLeftMovesIntoASmallerPoolOnceItWouldFillAQuarter() {
        Level level = new Level();
        for (int i = 0; i < 12; i++) {
            level.block(i % 6, 0, i / 6, i + 1);
        }
        LightCache cache = cache();
        cache.beginFrame(1, level);
        cache.require(level, 0, 2, 2, 2, 94, 14, 30);
        cache.beginFrame(2, level);
        cache.require(level, 0, 2, 2, 2, 94, 14, 30);
        assertEquals(64, cache.capacity());
        drain(cache);
        // three left would fill more than a quarter of 2³
        ask(cache, level, 3, 20_000, 5, 0, 1);
        askAgain(cache, level, 20_000, 4, 0, 1);
        askAgain(cache, level, 20_000, 3, 0, 1);
        cache.maintain(20_000, 10_000);
        assertEquals(3, cache.kept());
        assertEquals(64, cache.capacity());
        // two would not
        ask(cache, level, 4, 30_000, 5, 0, 1);
        askAgain(cache, level, 30_000, 4, 0, 1);
        cache.clean();
        cache.maintain(30_000, 10_000);
        assertEquals(2, cache.kept());
        assertEquals(8, cache.capacity());
        assertEquals(12, blockLight(cache, 5, 0, 1));
        assertEquals(11, blockLight(cache, 4, 0, 1));
        assertEquals(-1, blockLight(cache, 3, 0, 1));
        assertEquals(2, drain(cache).size(), "each sent again where it is now");
        assertTrue(cache.pagesDirty());
    }

    @Test
    void nothingLeftLetsGoOfEverythingAndAskingAgainStartsOver() {
        Level level = new Level();
        level.block(0, 0, 0, 5);
        LightCache cache = cache();
        ask(cache, level, 1, 0, 0, 0, 0);
        cache.maintain(10_000, 10_000);
        assertEquals(0, cache.kept());
        assertEquals(0, cache.capacity());
        cache.place(0, 0, 0, 8, 4);
        ask(cache, level, 2, 10_000, 0, 0, 0);
        assertEquals(5, blockLight(cache, 0, 0, 0));
        assertEquals(8, cache.capacity());
    }

    @Test
    void anUnloadedColumnIsLetGo() {
        Level level = new Level();
        level.block(2, 3, 2, 9);
        LightCache cache = cache();
        ask(cache, level, 1, 0, 1, 0, 1);
        askAgain(cache, level, 0, 1, 2, 1);
        askAgain(cache, level, 0, 2, 3, 2);
        cache.releaseColumn(1, 1);
        assertEquals(1, cache.kept());
        assertEquals(-1, blockLight(cache, 1, 0, 1));
        assertEquals(-1, blockLight(cache, 1, 2, 1));
        assertEquals(9, blockLight(cache, 2, 3, 2));
    }

    @Test
    void sectionsTheWindowLeavesAreLetGoAndTheRestKeepTheirLight() {
        Level level = new Level();
        level.block(5, 0, 5, 9);
        LightCache cache = cache();
        ask(cache, level, 1, 0, 0, 0, 0);
        askAgain(cache, level, 0, 5, 0, 5);
        cache.clean();
        cache.place(3, 0, 3, 8, 4);
        assertEquals(1, cache.kept());
        assertEquals(-1, blockLight(cache, 0, 0, 0));
        assertEquals(9, blockLight(cache, 5, 0, 5));
        assertEquals(0, cache.dirtyX0);
        assertEquals(7, cache.dirtyX1, "the whole window sent again");
    }

    @Test
    void aSectionReadMarksOnlyItsOwnPageChanged() {
        Level level = new Level();
        LightCache cache = cache();
        cache.clean();
        ask(cache, level, 1, 0, 2, 1, 3);
        assertEquals(2, cache.dirtyX0);
        assertEquals(2, cache.dirtyX1);
        assertEquals(1, cache.dirtyY0);
        assertEquals(1, cache.dirtyY1);
        assertEquals(3, cache.dirtyZ0);
        assertEquals(3, cache.dirtyZ1);
    }

    @Test
    void nothingIsReadBeforeTheWindowIsPlaced() {
        Level level = new Level();
        LightCache cache = new LightCache(2, 4, 8, 4);
        ask(cache, level, 1, 0, 0, 0, 0);
        assertEquals(0, cache.kept());
        assertEquals(0, cache.capacity());
    }

    @Test
    void aSmallerWindowHasNoChangedBoxPastIt() {
        Level level = new Level();
        LightCache cache = cache();
        ask(cache, level, 1, 0, 7, 3, 7);
        cache.place(0, 0, 0, 4, 2);
        assertEquals(3, cache.dirtyX1);
        assertEquals(1, cache.dirtyY1);
        assertEquals(3, cache.dirtyZ1);
    }

    @Test
    void outsideTheWindowNothingIsRead() {
        Level level = new Level();
        LightCache cache = cache();
        ask(cache, level, 1, 0, 9, 0, 0);
        ask(cache, level, 2, 0, 0, 5, 0);
        assertEquals(0, cache.kept());
    }

    @Test
    void atTheLargestPoolTheLongestUnaskedForIsLetGoButNeverOneAskedForThisFrameOrTheLast() {
        Level level = new Level();
        level.block(7, 0, 7, 13);
        // 1 brick to start, 2³ at most
        LightCache cache = new LightCache(1, 2, 64, 64);
        cache.place(0, 0, 0, 8, 4);
        cache.beginFrame(1, level);
        for (int x = 0; x < 8; x++) {
            askAgain(cache, level, 0, x, 0, 0);
        }
        assertEquals(8, cache.kept());
        // x 6 and 7 last asked for in frame 1, 4 and 5 in frame 2, 0 to 3 in frame 3
        cache.beginFrame(2, level);
        for (int x = 0; x < 6; x++) {
            askAgain(cache, level, 0, x, 0, 0);
        }
        cache.beginFrame(3, level);
        for (int x = 0; x < 4; x++) {
            askAgain(cache, level, 0, x, 0, 0);
        }
        cache.beginFrame(4, level);
        askAgain(cache, level, 0, 0, 0, 1);
        askAgain(cache, level, 0, 0, 0, 2);
        assertEquals(-1, blockLight(cache, 6, 0, 0));
        assertEquals(-1, blockLight(cache, 7, 0, 0));
        assertTrue(blockLight(cache, 4, 0, 0) >= 0);
        assertTrue(blockLight(cache, 5, 0, 0) >= 0);
        askAgain(cache, level, 0, 0, 0, 3);
        askAgain(cache, level, 0, 0, 0, 4);
        assertEquals(-1, blockLight(cache, 4, 0, 0));
        assertEquals(-1, blockLight(cache, 5, 0, 0));
        for (int x = 0; x < 4; x++) {
            assertTrue(blockLight(cache, x, 0, 0) >= 0, "asked for last frame: kept, " + x);
        }
        askAgain(cache, level, 0, 7, 0, 7);
        assertEquals(-1, blockLight(cache, 7, 0, 7), "nothing left to let go: taken at the one place");
        assertEquals(8, cache.kept());
        IntArrayList sent = drain(cache);
        assertEquals(8, sent.size(), "a brick taken again before it was sent is sent once");
        assertEquals(8, new IntOpenHashSet(sent).size());
    }

    @Test
    void bricksNotSentYetWhenThePoolShrinksAreSentOnceEachWhereTheyAreNow() {
        Level level = new Level();
        for (int i = 0; i < 12; i++) {
            level.block(i % 6, 0, i / 6, i + 1);
        }
        LightCache cache = cache();
        cache.beginFrame(1, level);
        cache.require(level, 0, 2, 2, 2, 94, 14, 30);
        cache.beginFrame(2, level);
        cache.require(level, 0, 2, 2, 2, 94, 14, 30);
        ask(cache, level, 3, 20_000, 5, 0, 1);
        askAgain(cache, level, 20_000, 4, 0, 1);
        cache.maintain(20_000, 10_000);
        assertEquals(8, cache.capacity());
        IntArrayList sent = drain(cache);
        IntOpenHashSet bricks = new IntOpenHashSet();
        bricks.add(cache.window.pages[cache.window.page(5, 0, 1)] - 1);
        bricks.add(cache.window.pages[cache.window.page(4, 0, 1)] - 1);
        assertEquals(2, sent.size());
        assertEquals(bricks, new IntOpenHashSet(sent));
        assertEquals(12, blockLight(cache, 5, 0, 1));
        assertEquals(11, blockLight(cache, 4, 0, 1));
    }

    @Test
    void aBrickLetGoBeforeItWasSentIsNotSent() {
        Level level = new Level();
        LightCache cache = cache();
        ask(cache, level, 1, 0, 1, 0, 1);
        cache.releaseColumn(1, 1);
        assertTrue(drain(cache).isEmpty());
    }

    @Test
    void aBrickTakenAgainBeforeItWasSentIsSentOnceWithItsNewSection() {
        Level level = new Level();
        level.block(2, 0, 2, 6);
        LightCache cache = cache();
        ask(cache, level, 1, 0, 1, 0, 1);
        cache.releaseColumn(1, 1);
        askAgain(cache, level, 0, 2, 0, 2);
        IntArrayList sent = drain(cache);
        assertEquals(1, sent.size());
        assertEquals(sent.getInt(0) + 1, cache.window.pages[cache.window.page(2, 0, 2)]);
    }

    /** The check walks the bricks in turn from where it stopped: after letting go of more, it starts over. */
    @Test
    void checkingAfterLettingGoOfEverythingStartsOver() {
        Level level = new Level();
        LightCache cache = new LightCache(2, 4, 64, 4);
        cache.place(0, 0, 0, 8, 4);
        cache.beginFrame(1, level);
        cache.require(level, 0, 2, 2, 2, 126, 14, 46);
        for (int frame = 2; frame < 6; frame++) {
            cache.beginFrame(frame, level);
            cache.require(level, 0, 2, 2, 2, 126, 14, 46);
        }
        cache.reset();
        cache.place(0, 0, 0, 8, 4);
        ask(cache, level, 6, 0, 0, 0, 0);
        assertDoesNotThrow(() -> cache.beginFrame(7, level));
    }

    @Test
    void resetLetsGoOfEverything() {
        Level level = new Level();
        level.block(0, 0, 0, 5);
        LightCache cache = cache();
        ask(cache, level, 1, 0, 0, 0, 0);
        cache.reset();
        assertEquals(0, cache.kept());
        assertEquals(0, cache.capacity());
        assertEquals(0, cache.window.bricks.length);
        assertFalse(cache.hasPending());
    }

    /** Layers by section; each set is a new object, as the engine hands out a copy on a change. */
    private static final class Level implements LightBricks.Source {
        private final Map<Long, DataLayer> block = new HashMap<>();
        private final Map<Long, DataLayer> sky = new HashMap<>();
        boolean hasSky = true;

        void block(int sx, int sy, int sz, int value) {
            block.put(SectionPos.asLong(sx, sy, sz), new DataLayer(value));
        }

        void sky(int sx, int sy, int sz, int value) {
            sky.put(SectionPos.asLong(sx, sy, sz), new DataLayer(value));
        }

        @Nullable
        @Override
        public DataLayer layer(LightLayer layer, int x, int y, int z) {
            return (layer == LightLayer.BLOCK ? block : sky).get(SectionPos.asLong(x, y, z));
        }

        @Override
        public boolean hasSkyLight() {
            return hasSky;
        }

        @Override
        public int topSection() {
            return 4;
        }
    }
}

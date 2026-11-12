package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.RollbackBlackboard.EntrySettings;
import com.lowdragmc.entitystudio.core.movement.RollbackBlackboard.PersistencePolicy;
import com.lowdragmc.entitystudio.core.movement.RollbackBlackboard.RollbackPolicy;
import org.junit.jupiter.api.Test;

/**
 * <b>The rollback blackboard</b> — Unreal's {@code URollbackBlackboard}, rule by rule: entries are
 * declared with policies, a frame's writes become visible when it ends, a value is readable for as
 * long as its persistence says, a rollback erases what was written at or after the frame rewound
 * to and keeps the rest, and a prediction writes nothing that outlives it.
 */
class RollbackBlackboardTest {

    private static final String KEY = "es:test/value";

    private static RollbackBlackboard board(EntrySettings settings) {
        RollbackBlackboard board = new RollbackBlackboard();
        board.createEntry(KEY, Integer.class, settings);
        return board;
    }

    /** Runs frame {@code frame}, writing {@code value} in it when it is not null. */
    private static void frame(RollbackBlackboard board, int frame, Integer value) {
        board.beginSimulationFrame(frame);
        if (value != null) {
            board.trySet(KEY, value);
        }
        board.endSimulationFrame();
    }

    /** What a frame {@code frame} would read, without writing anything. */
    private static Integer readIn(RollbackBlackboard board, int frame) {
        board.beginSimulationFrame(frame);
        Integer value = board.tryGet(KEY, Integer.class);
        board.endSimulationFrame();
        return value;
    }

    // ---- entries ----

    /** Only a declared entry can be written, and only with its type — Unreal's TrySet returning false. */
    @Test
    void onlyADeclaredEntryOfTheRightTypeCanBeWritten() {
        RollbackBlackboard board = board(EntrySettings.defaults());
        assertTrue(board.hasEntry(KEY));
        assertFalse(board.trySet("es:test/undeclared", 1));
        assertFalse(board.trySet(KEY, "not an integer"));
        assertTrue(board.trySet(KEY, 1));
    }

    /** The first declaration's policies stand — Unreal logs and keeps them. */
    @Test
    void declaringAnEntryAgainKeepsTheFirst() {
        RollbackBlackboard board = board(EntrySettings.defaults().persisting(PersistencePolicy.CURRENT_FRAME_ONLY));
        assertFalse(board.createEntry(KEY, Integer.class, EntrySettings.defaults()));

        frame(board, 1, 7);
        assertNull(readIn(board, 2), "still current-frame-only");
    }

    /** Unreal's three presets, policy for policy ({@code RollbackBlackboardLibrary.cpp:8-37}). */
    @Test
    void thePresetsAreUnreals() {
        assertEquals(
                new EntrySettings(
                        RollbackBlackboard.SizingPolicy.FIXED_DECLARED_SIZE,
                        6,
                        PersistencePolicy.FOREVER,
                        RollbackPolicy.INVALIDATED_ON_ROLLBACK),
                EntrySettings.event(6));
        assertEquals(
                new EntrySettings(
                        RollbackBlackboard.SizingPolicy.SINGLE_ENTRY,
                        0,
                        PersistencePolicy.CURRENT_FRAME_ONLY,
                        RollbackPolicy.INVALIDATED_ON_ROLLBACK),
                EntrySettings.singleFrame());
        assertEquals(
                new EntrySettings(
                        RollbackBlackboard.SizingPolicy.FIXED_DECLARED_SIZE,
                        30,
                        PersistencePolicy.FOREVER,
                        RollbackPolicy.INVALIDATED_ON_ROLLBACK),
                EntrySettings.rolling());
    }

    /** Unreal's buffer sizes: never under two, rounded up to a power of two. */
    @Test
    void anEntryKeepsAtLeastTwoSlotsInAPowerOfTwo() {
        assertEquals(2, EntrySettings.defaults().slots());
        assertEquals(2, EntrySettings.singleFrame().slots());
        assertEquals(4, EntrySettings.event(3).slots());
        assertEquals(4, EntrySettings.event(4).slots());
        assertEquals(8, EntrySettings.event(5).slots());
        assertEquals(32, EntrySettings.rolling().slots());
    }

    // ---- frames ----

    /** ⭐ What a frame writes is what the world reads once it has ended. */
    @Test
    void aFramesWriteIsReadOnceItEnds() {
        RollbackBlackboard board = board(EntrySettings.defaults());
        assertNull(board.tryGet(KEY, Integer.class), "no frame has run");

        frame(board, 1, 42);
        assertEquals(42, board.tryGet(KEY, Integer.class));
    }

    /** Several writes in one frame are one value, the last. */
    @Test
    void theLastWriteOfAFrameIsItsValue() {
        RollbackBlackboard board = board(EntrySettings.event(4));
        board.beginSimulationFrame(1);
        board.trySet(KEY, 1);
        board.trySet(KEY, 2);
        assertEquals(2, board.tryGet(KEY, Integer.class), "the frame reads its own write");
        board.endSimulationFrame();
        frame(board, 2, 3);

        board.beginRollback(2);
        board.endRollback();
        assertEquals(2, board.tryGet(KEY, Integer.class), "frame 1 left one value, not two");
    }

    // ---- persistence ----

    @Test
    void foreverLastsUntilReplaced() {
        RollbackBlackboard board = board(EntrySettings.defaults());
        frame(board, 5, 1);
        assertEquals(1, readIn(board, 6));
        assertEquals(1, readIn(board, 60));
    }

    @Test
    void throughNextFrameLastsOneFrameMore() {
        RollbackBlackboard board = board(EntrySettings.defaults().persisting(PersistencePolicy.THROUGH_NEXT_FRAME));
        frame(board, 5, 1);
        assertEquals(1, board.tryGet(KEY, Integer.class), "the frame it was set in");
        assertEquals(1, readIn(board, 6));
        assertNull(readIn(board, 7));
    }

    @Test
    void currentFrameOnlyLastsTheFrame() {
        RollbackBlackboard board = board(EntrySettings.defaults().persisting(PersistencePolicy.CURRENT_FRAME_ONLY));
        board.beginSimulationFrame(5);
        board.trySet(KEY, 1);
        assertEquals(1, board.tryGet(KEY, Integer.class));
        board.endSimulationFrame();
        assertEquals(1, board.tryGet(KEY, Integer.class), "the frame it was set in just ended");
        assertNull(readIn(board, 6));
    }

    // ---- rollback ----

    /**
     * ⭐⭐ A rollback erases what was written at or after the frame rewound to, and keeps what came
     * before it.
     */
    @Test
    void aRollbackKeepsWhatCameBeforeTheFrameRewoundTo() {
        RollbackBlackboard board = board(EntrySettings.event(4));
        for (int f = 1; f <= 4; f++) {
            frame(board, f, f * 10);
        }

        board.beginRollback(3);
        board.endRollback();
        assertEquals(20, board.tryGet(KEY, Integer.class), "frames 3 and 4 are gone; 2's stands");

        frame(board, 3, 33); // the replay writes frame 3 again
        assertEquals(33, board.tryGet(KEY, Integer.class));
        board.beginRollback(3);
        board.endRollback();
        assertEquals(20, board.tryGet(KEY, Integer.class), "and it goes again, back to frame 2's");
    }

    /**
     * Past the history kept, nothing is left rather than something wrong — and not merely hidden
     * from a reader in the past: a later frame does not find it either.
     */
    @Test
    void aRollbackPastTheHistoryLeavesNothing() {
        RollbackBlackboard board = board(EntrySettings.event(2));
        for (int f = 1; f <= 5; f++) {
            frame(board, f, f);
        }
        board.beginRollback(2);
        board.endRollback();
        assertNull(board.tryGet(KEY, Integer.class), "frame 1's value was overwritten long ago");
        assertNull(readIn(board, 6), "and frame 5's was erased, not just out of sight");
    }

    /**
     * An entry that ignores rollbacks keeps its value through one — though, by the rule that a
     * reader in the past cannot see a value from its future, not to the frames before it was set.
     */
    @Test
    void anEntryThatIgnoresRollbacksKeepsItsValue() {
        RollbackBlackboard board = board(EntrySettings.defaults().onRollback(RollbackPolicy.IGNORE_ROLLBACK));
        frame(board, 5, 9);
        board.beginRollback(3);
        board.endRollback();
        assertNull(board.tryGet(KEY, Integer.class), "the world is back at frame 3");
        assertEquals(9, readIn(board, 5));
    }

    // ---- prediction ----

    /**
     * ⭐ A prediction reads the live value, writes into its own slot, and leaves nothing behind —
     * not for the world, and not for the next prediction.
     */
    @Test
    void aPredictionWritesNothingThatOutlivesIt() {
        RollbackBlackboard board = board(EntrySettings.defaults());
        frame(board, 1, 5);

        board.beginPredictionFrame();
        assertEquals(5, board.tryGet(KEY, Integer.class), "reads the live value");
        board.trySet(KEY, 6);
        assertEquals(6, board.tryGet(KEY, Integer.class), "then its own");
        board.beginPredictionFrame(); // a second predicted step
        assertEquals(6, board.tryGet(KEY, Integer.class));
        board.endPrediction();

        assertEquals(5, board.tryGet(KEY, Integer.class), "the live value was never touched");
        board.beginPredictionFrame();
        assertEquals(5, board.tryGet(KEY, Integer.class), "and the next prediction starts clean");
        board.endPrediction();
    }

    // ---- restarting ----

    /**
     * ⭐ A restart forgets the values and keeps the entries, so a simulation counting from zero again
     * is not reading — or failing to read — values stamped in another numbering.
     */
    @Test
    void aRestartForgetsTheValuesAndKeepsTheEntries() {
        RollbackBlackboard board = board(EntrySettings.event(4));
        frame(board, 5000, 7);
        assertNull(readIn(board, 3), "why: frame 3 is in the past of frame 5000's value");

        board.restart();

        assertTrue(board.hasEntry(KEY));
        assertNull(board.tryGet(KEY, Integer.class));
        assertNull(readIn(board, 6000), "gone, not just out of sight");
        frame(board, 1, 8);
        assertEquals(8, board.tryGet(KEY, Integer.class), "and the numbering starts again");
    }

    // ---- misuse ----

    @Test
    void framesDoNotNest() {
        RollbackBlackboard board = board(EntrySettings.defaults());
        board.beginSimulationFrame(1);
        assertThrows(IllegalStateException.class, () -> board.beginSimulationFrame(2));
        assertThrows(IllegalStateException.class, () -> board.beginRollback(1));
        assertThrows(IllegalStateException.class, board::restart);
        board.endSimulationFrame();
        assertThrows(IllegalStateException.class, board::endSimulationFrame);
        assertThrows(IllegalStateException.class, board::endPrediction);
    }

    /** Outside a frame, a write lands on the committed frame — Unreal's external TrySet. */
    @Test
    void aWriteOutsideAFrameLandsOnTheCommittedFrame() {
        RollbackBlackboard board = board(EntrySettings.event(4));
        frame(board, 3, 1);
        assertTrue(board.trySet(KEY, 2));
        assertEquals(2, board.tryGet(KEY, Integer.class));
        board.beginRollback(3);
        board.endRollback();
        assertNull(board.tryGet(KEY, Integer.class), "stamped with frame 3, so a rollback to 3 takes it");
    }
}

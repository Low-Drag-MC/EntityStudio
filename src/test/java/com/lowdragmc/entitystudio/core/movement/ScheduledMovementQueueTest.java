package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffect;
import com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Effects and moves waiting for a frame</b> — Unreal's scheduled queues, with the one thing
 * Unreal's lose kept: a replay runs an entry again on exactly the frame it ran on.
 */
class ScheduledMovementQueueTest {

    private final List<InstantMoveEffect> effects = new ArrayList<>();
    private final List<LayeredMove> moves = new ArrayList<>();

    /** How many effects frame {@code frame} runs, run for the first time. */
    private int effectsOn(ScheduledMovementQueue queue, int frame) {
        return run(queue, frame, false);
    }

    /** How many effects frame {@code frame} runs when it is replayed. */
    private int replayedOn(ScheduledMovementQueue queue, int frame) {
        return run(queue, frame, true);
    }

    private int run(ScheduledMovementQueue queue, int frame, boolean replaying) {
        effects.clear();
        moves.clear();
        queue.due(frame, replaying, effects, moves);
        return effects.size();
    }

    private static InstantMoveEffect effect() {
        return TeleportEffect.to(1, 2, 3);
    }

    private static LayeredMove move() {
        return LinearVelocityMove.push(new Vector3f(0f, 0f, 4f), 1f, MoveMixMode.ADDITIVE_VELOCITY);
    }

    /** ⭐ On its frame, and not before or after. */
    @Test
    void anEntryRunsOnItsFrame() {
        ScheduledMovementQueue queue = new ScheduledMovementQueue();
        assertTrue(queue.schedule(1L, 5, effect()));

        assertEquals(0, effectsOn(queue, 4));
        assertEquals(1, effectsOn(queue, 5));
        assertEquals(0, effectsOn(queue, 6));
    }

    /** One that arrived too late for its frame runs on the first frame after it — Unreal's ">=". */
    @Test
    void aLateEntryRunsOnTheFirstFrameAfter() {
        ScheduledMovementQueue queue = new ScheduledMovementQueue();
        queue.schedule(1L, 3, effect());

        assertEquals(1, effectsOn(queue, 5));
        assertEquals(0, effectsOn(queue, 6));
        assertEquals(0, effectsOn(queue, 5 + 1), "not twice");
    }

    /**
     * ⭐⭐ A replay runs it again on the frame it ran on — and only there. A correction needs nothing
     * from the queue.
     */
    @Test
    void aReplayRunsItAgainOnTheSameFrame() {
        ScheduledMovementQueue queue = new ScheduledMovementQueue();
        queue.schedule(1L, 5, effect());
        for (int f = 1; f <= 7; f++) {
            effectsOn(queue, f);
        }

        // replayed from frame 3
        assertEquals(0, replayedOn(queue, 3));
        assertEquals(0, replayedOn(queue, 4));
        assertEquals(1, replayedOn(queue, 5), "on the frame it ran on");
        assertEquals(0, replayedOn(queue, 6));
        assertEquals(0, replayedOn(queue, 7));
    }

    /**
     * ⚠️⚠️ But a frame run again without being replayed runs nothing that ran on it: a server whose
     * driver has gone quiet runs the body as the last request, tick after tick, and what ran on that
     * request relaunched the body on every one of them.
     */
    @Test
    void aFrameRunAgainOutsideAReplayDoesNotRunWhatRanOnIt() {
        ScheduledMovementQueue queue = new ScheduledMovementQueue();
        queue.schedule(1L, 5, effect());
        assertEquals(1, effectsOn(queue, 5));

        for (int silent = 0; silent < 3; silent++) {
            assertEquals(0, effectsOn(queue, 5), "silent tick " + silent);
        }
        assertEquals(1, replayedOn(queue, 5), "and a replay of it still does");
    }

    /**
     * ⭐ A correction covering an arrival that came late with it: the server's state already has it,
     * so the replay the correction makes does not run it again.
     */
    @Test
    void whatACorrectionAlreadyCoversIsNotRunAgain() {
        ScheduledMovementQueue queue = new ScheduledMovementQueue();
        for (int f = 1; f <= 6; f++) {
            effectsOn(queue, f);
        }
        queue.schedule(1L, 4, effect());   // late, for a frame already run
        queue.schedule(2L, 8, effect());   // on time, for one to come

        queue.ranThrough(5);   // a correction for the end of frame 5, replaying from 6

        assertEquals(0, replayedOn(queue, 6), "the late one is in the corrected state");
        assertEquals(1, effectsOn(queue, 8), "the one for later still runs, once");
    }

    /** And a replay that passes over a late arrival puts it where it belongs. */
    @Test
    void aReplayPutsALateArrivalOnItsFrame() {
        ScheduledMovementQueue queue = new ScheduledMovementQueue();
        for (int f = 1; f <= 6; f++) {
            effectsOn(queue, f);
        }
        queue.schedule(1L, 4, effect());   // for a frame already run

        assertEquals(0, replayedOn(queue, 3));
        assertEquals(1, replayedOn(queue, 4), "the replay runs it on its own frame");
        assertEquals(0, replayedOn(queue, 5));
        assertEquals(0, replayedOn(queue, 6));
    }

    /** Hearing of the same scheduling twice — a replayed request, a resent message — schedules once. */
    @Test
    void theSameOriginIsScheduledOnce() {
        ScheduledMovementQueue queue = new ScheduledMovementQueue();
        assertTrue(queue.schedule(7L, 5, effect()));
        assertFalse(queue.schedule(7L, 5, effect()));
        assertFalse(queue.schedule(7L, 9, move()), "whatever it says the second time");

        assertEquals(1, effectsOn(queue, 5));
        assertTrue(moves.isEmpty());
    }

    /**
     * ⭐ Copies out, so what a frame does to a move — its elapsed time — cannot reach the replay of
     * that frame, which has to start the move afresh.
     */
    @Test
    void whatComesDueIsACopy() {
        ScheduledMovementQueue queue = new ScheduledMovementQueue();
        LayeredMove scheduled = move();
        InstantMoveEffect scheduledEffect = effect();
        queue.schedule(1L, 5, scheduled);
        queue.schedule(2L, 5, scheduledEffect);

        effectsOn(queue, 5);
        LayeredMove first = moves.get(0);
        InstantMoveEffect firstEffect = effects.get(0);
        assertNotSame(scheduled, first, "not the caller's either");
        assertNotSame(scheduledEffect, firstEffect);
        first.elapsed = 0.9f;

        replayedOn(queue, 5);
        LayeredMove again = moves.get(0);
        assertNotSame(first, again);
        assertNotSame(firstEffect, effects.get(0));
        assertEquals(0f, again.elapsed);
    }

    /** Scheduled before any frame is known, it is pinned by the first to ask: 1 is that one. */
    @Test
    void aDelayIsPinnedByTheFirstFrameToAsk() {
        ScheduledMovementQueue queue = new ScheduledMovementQueue();
        queue.scheduleAfter(1L, 3, effect());

        assertEquals(0, effectsOn(queue, 100));
        assertEquals(0, effectsOn(queue, 101));
        assertEquals(1, effectsOn(queue, 102), "the third frame to ask");
    }

    /**
     * When the numbering starts again, what ran is forgotten — it can no longer be replayed — and what
     * is waiting keeps the wait it had left.
     */
    @Test
    void aRestartKeepsTheWaitAndForgetsWhatRan() {
        ScheduledMovementQueue queue = new ScheduledMovementQueue();
        queue.schedule(1L, 10, effect());
        queue.schedule(2L, 3, effect());
        for (int f = 1; f <= 4; f++) {
            effectsOn(queue, f);
        }

        queue.restart(5);   // frame 5 would have been next: entry 1 had six frames to go

        assertFalse(queue.has(2L), "what ran is forgotten");
        for (int f = 0; f <= 4; f++) {
            assertEquals(0, effectsOn(queue, f), "frame " + f);
        }
        assertEquals(1, effectsOn(queue, 5), "the sixth frame of the new numbering");
    }

    /** What ran longer ago than any replay reaches is let go. */
    @Test
    void whatRanLongAgoIsForgotten() {
        ScheduledMovementQueue queue = new ScheduledMovementQueue();
        queue.schedule(1L, 5, effect());
        effectsOn(queue, 5);

        effectsOn(queue, 5 + ScheduledMovementQueue.REPLAY_WINDOW);
        assertTrue(queue.has(1L), "still replayable");
        effectsOn(queue, 6 + ScheduledMovementQueue.REPLAY_WINDOW);
        assertFalse(queue.has(1L));
    }

    /** It is fed from the wire, so it is bounded. */
    @Test
    void theQueueIsBounded() {
        ScheduledMovementQueue queue = new ScheduledMovementQueue();
        for (int i = 0; i < ScheduledMovementQueue.MAX_ENTRIES; i++) {
            assertTrue(queue.schedule(i, 100, effect()));
        }
        assertFalse(queue.schedule(ScheduledMovementQueue.MAX_ENTRIES, 100, effect()));
    }

    /**
     * ⚠️ By what is waiting. What ran is kept for as long as a replay could reach it, and counting
     * that refused every schedule after the 32nd in a few seconds of play.
     */
    @Test
    void theBoundIsOnWhatIsWaitingNotOnWhatIsKept() {
        ScheduledMovementQueue queue = new ScheduledMovementQueue();
        for (int i = 0; i < ScheduledMovementQueue.MAX_ENTRIES; i++) {
            assertTrue(queue.schedule(i, 5, effect()));
        }
        assertEquals(ScheduledMovementQueue.MAX_ENTRIES, effectsOn(queue, 5), "all ran, and are kept for replays");
        assertTrue(queue.schedule(ScheduledMovementQueue.MAX_ENTRIES, 9, effect()), "and room for more");
    }

    /** Effects and moves come out as what they are, in the order they were scheduled. */
    @Test
    void effectsAndMovesComeOutInOrder() {
        ScheduledMovementQueue queue = new ScheduledMovementQueue();
        InstantMoveEffect first = TeleportEffect.to(1, 1, 1);
        InstantMoveEffect second = TeleportEffect.to(2, 2, 2);
        queue.schedule(1L, 5, first);
        queue.schedule(2L, 5, move());
        queue.schedule(3L, 5, second);

        effectsOn(queue, 5);

        assertEquals(2, effects.size());
        assertEquals(1, moves.size());
        assertEquals(1.0, ((TeleportEffect) effects.get(0)).targetLocation.x, 1e-9);
        assertEquals(2.0, ((TeleportEffect) effects.get(1)).targetLocation.x, 1e-9);
    }
}

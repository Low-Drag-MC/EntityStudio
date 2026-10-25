package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>What the server keeps when a client's requests arrive faster than it spends them</b> — Unreal's fixed-tick input
 * buffer (doc 54 §11): every move a server that fell behind received is run as it catches up, only a client more than
 * the buffer ahead loses its oldest, and a backlog that stands is caught up on a tenth faster, as Unreal's time
 * dilation drains its buffer to two.
 *
 * <h2>⚠️ The play this is taken from</h2>
 *
 * <p>The boss fight's first seconds: the server stalled for 214 ms, the driver's moves kept coming, and the queue — then
 * four long, dropping the oldest — threw two of them away. The server ran two steps fewer than the client and pulled the
 * player back by 0.86 blocks.
 */
class ServerPredictionTest {

    /** One request, with a stick position so that it is never empty for the wrong reason. */
    private static MoveIntent walking(int seq) {
        MoveIntent move = new MoveIntent(seq);
        move.block(CharacterIntentBlock.TYPE).forward = 1f;
        return move;
    }

    private static MoveBatch batchOf(int from, int to) {
        List<MoveIntent> moves = new ArrayList<>();
        for (int seq = from; seq <= to; seq++) {
            moves.add(walking(seq));
        }
        return new MoveBatch(1, moves, 0, 0, 0, 0f, "es:walking", MoveBatch.NO_TRACK, 0);
    }

    /**
     * A server that stalled a fifth of a second — twelve moves arrived before it ran again — runs every one of them,
     * in order, as it catches up its ticks.
     */
    @Test
    void aServerThatFellBehindRunsEveryMoveItReceived() {
        ServerPrediction stream = new ServerPrediction();
        stream.receive(batchOf(1, 12));
        assertEquals(12, stream.backlog(), "nothing thrown away for arriving together");

        List<Integer> ran = new ArrayList<>();
        for (int tick = 0; tick < 12; tick++) {
            stream.dueThisTick().forEach(move -> ran.add(move.seq()));
        }
        List<Integer> every = new ArrayList<>();
        for (int seq = 1; seq <= 12; seq++) {
            every.add(seq);
        }
        assertEquals(every, ran, "every move run, none skipped");
    }

    /** Past Unreal's buffer the oldest go: a client a second and a half ahead is corrected, as Unreal's is. */
    @Test
    void pastUnrealsBufferTheOldestGo() {
        ServerPrediction stream = new ServerPrediction();
        stream.receive(batchOf(1, 40));
        assertEquals(32, stream.backlog());
        MoveIntent oldest = stream.oldestPending();
        assertNotNull(oldest);
        assertEquals(9, oldest.seq(), "the newest thirty-two kept");
    }

    /**
     * ⚠️ A client that stalled longer than the server had credit for leaves a backlog behind it, and with one move
     * arriving and one spent each tick it would stand for ever — the body permanently late for everybody watching. It is
     * caught up on a tenth faster, down to two, and no faster: one move more every ten ticks.
     */
    @Test
    void aStandingBacklogIsCaughtUpOnATenthFaster() {
        ServerPrediction stream = new ServerPrediction();
        stream.receive(batchOf(1, 7));
        int next = 8;
        List<Integer> ran = new ArrayList<>();
        int mostInATick = 0;
        for (int tick = 0; tick < 60; tick++) {
            stream.receive(batchOf(next, next));
            next++;
            List<MoveIntent> due = stream.dueThisTick();
            mostInATick = Math.max(mostInATick, due.size());
            due.forEach(move -> ran.add(move.seq()));
        }
        assertTrue(stream.backlog() <= 2, "drained to two: " + stream.backlog());
        assertTrue(mostInATick <= 2, "a tenth faster, not a burst: " + mostInATick);
        for (int i = 0; i < ran.size(); i++) {
            assertEquals(i + 1, ran.get(i), "in order and none skipped");
        }
    }
}

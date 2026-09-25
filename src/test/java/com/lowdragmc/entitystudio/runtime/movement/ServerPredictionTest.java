package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MontageMoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>What the server keeps when a client's requests arrive faster than it can spend them.</b>
 *
 * <p>Trimming the queue is right for <i>intent</i> — a stick position four ticks old is worth
 * nothing, and Unreal's own prediction backend trims the same way. It is wrong for a <i>decision</i>:
 * a montage START is said once and nothing downstream ever says it again, while a position has a
 * correction to repair it.
 *
 * <h2>⚠️ The play this is taken from</h2>
 *
 * <p>The first play of a montage decodes its clip on the spot (~190 ms, four ticks). The client's
 * game loop is frozen for it, sends nothing, then bursts the ticks it missed. The burst overran the
 * queue and the oldest request — the one carrying the START — was discarded. The server then had
 * neither the montage nor its travel, so the body was driven by the walking mode with the movement
 * key held: the animation played on the spot while the player walked through it, and the server
 * corrected the client back by 0.87 blocks.
 *
 * <p>⚠️ Nothing was lost on the wire. Minecraft's channel is TCP and every request is repeated three
 * times over ({@code MoveBatch.REDUNDANCY}); the server received it and then threw it away.
 */
class ServerPredictionTest {

    /** Longer than the queue is allowed to be, so the oldest are certain to be trimmed. */
    private static final int BURST = 8;

    private static final String REF = "montage/light.es_montage.nbt";

    /** One request, with a stick position so that it is never empty for the wrong reason. */
    private static MoveIntent walking(int seq) {
        MoveIntent move = new MoveIntent(seq);
        move.block(CharacterIntentBlock.TYPE).forward = 1f;
        return move;
    }

    private static MoveBatch batchOf(List<MoveIntent> moves) {
        return new MoveBatch(1, moves, 0, 0, 0, 0f, "es:walking", MoveBatch.NO_TRACK, 0);
    }

    @Test
    void aTrimmedRequestHandsItsMontageDecisionToTheOldestSurvivor() {
        ServerPrediction stream = new ServerPrediction();
        List<MoveIntent> burst = new ArrayList<>();
        for (int seq = 1; seq <= BURST; seq++) {
            MoveIntent move = walking(seq);
            if (seq == 1) {
                // the press that started the montage, on the first tick of the burst — the one the
                // trim reaches first
                move.block(MontageMoveIntentBlock.TYPE).start(REF, 0.4f, 1f, 17);
            }
            burst.add(move);
        }

        stream.receive(batchOf(burst));

        assertTrue(stream.backlog() < BURST, "the queue was trimmed at all: " + stream.backlog());
        MoveIntent oldest = stream.oldestPending();
        assertNotNull(oldest, "something survived");
        assertTrue(oldest.seq() > 1, "and the request that carried it did not: seq " + oldest.seq());

        MontageMoveIntentBlock decision = oldest.peek(MontageMoveIntentBlock.TYPE);
        assertNotNull(decision, "the decision came with it rather than being discarded");
        assertTrue(decision.isStart());
        assertEquals(REF, decision.montageRef);
        // ⚠️ The position too. A decision that arrived without its anchor would start the travel
        // from the montage's beginning, which for a combo's later stage is a different animation.
        assertEquals(0.4f, decision.startPosition, 1e-4f, "anchored where the client played it");
        assertEquals(1f, decision.playRate, 1e-4f);
        // ⚠️ And the play it belongs to: the server holds a START to its own play under this key and
        // refuses one under none, so a decision carried without it would be carried only to be refused.
        assertEquals(17, decision.predictionKey, "the key came with it");
    }

    /**
     * ⚠️ The survivor's own word is the newer one and wins — the same rule
     * {@code MovementComponent.requestMontageMove} applies to two decisions made on one tick, where
     * a START "replaces whatever is running" and therefore subsumes an older one.
     */
    @Test
    void aSurvivorThatMadeItsOwnDecisionKeepsIt() {
        ServerPrediction stream = new ServerPrediction();
        // the trimmed request says one thing; every survivor after it says another. The carry walks
        // the older one down the queue and must stop at the first survivor, which has its own.
        List<MoveIntent> burst = new ArrayList<>();
        for (int seq = 1; seq <= BURST; seq++) {
            MoveIntent move = walking(seq);
            if (seq == 1) {
                move.block(MontageMoveIntentBlock.TYPE).start("montage/old.es_montage.nbt", 0f, 1f, 5);
            } else {
                move.block(MontageMoveIntentBlock.TYPE).start(REF, 2.5f, 1f, 6);
            }
            burst.add(move);
        }

        stream.receive(batchOf(burst));

        MoveIntent oldest = stream.oldestPending();
        assertNotNull(oldest, "something survived");
        MontageMoveIntentBlock held = oldest.peek(MontageMoveIntentBlock.TYPE);
        assertNotNull(held);
        assertEquals(REF, held.montageRef,
                "the survivor's own decision is the newer word and is not overwritten");
        assertEquals(2.5f, held.startPosition, 1e-4f);
        assertEquals(6, held.predictionKey, "under its own play's key, not the trimmed one's");
    }

    /**
     * The control: with nothing to carry, trimming behaves exactly as it did — the queue is bounded
     * and stale stick positions are dropped, which is what it is for. Without this, "the decision
     * survived" could be true of a change that simply stopped trimming.
     */
    @Test
    void ordinaryIntentIsStillTrimmedAway() {
        ServerPrediction stream = new ServerPrediction();
        List<MoveIntent> burst = new ArrayList<>();
        for (int seq = 1; seq <= BURST; seq++) {
            burst.add(walking(seq));
        }

        stream.receive(batchOf(burst));

        int kept = stream.backlog();
        assertTrue(kept > 0 && kept < BURST, "still bounded, and not emptied: " + kept);
        MoveIntent oldest = stream.oldestPending();
        assertNotNull(oldest);
        assertTrue(oldest.seq() > 1, "the newest requests are the ones kept, not the oldest");
        MontageMoveIntentBlock decision = oldest.peek(MontageMoveIntentBlock.TYPE);
        assertTrue(decision == null || decision.isEmpty(), "and nothing was invented to carry");
    }
}

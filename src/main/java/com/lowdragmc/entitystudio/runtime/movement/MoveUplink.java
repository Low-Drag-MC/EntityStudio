package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MontageMoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The client half of "tell the server what I did" — one message a tick, carrying the last few.
 *
 * <p>Redundant rather than incremental, which is {@link MoveBatch}'s whole reason for existing: any
 * one message that arrives catches the server up, so a dropped packet costs nothing instead of
 * costing a correction. Nothing is acknowledged and nothing has to arrive in order.
 *
 * <p><b>Sent every tick, including ticks where nothing was pressed.</b> Silence is a signal —
 * {@code ServerPrediction} stops the body after ten quiet ticks — so a client that fell silent
 * because the player let go of everything would be treated as a client that fell off the network.
 *
 * <p>One of these per predicting mover. It has state (the ring), which is why it is not a static
 * helper: two players in a split-screen-shaped future are two rings, and a static one would have
 * been a table keyed by something — which is the shape doc 21 spent a milestone removing.
 */
final class MoveUplink {

    /** The last few requests, repeated in every message. */
    private final Deque<MoveIntent> recent = new ArrayDeque<>(MoveBatch.REDUNDANCY);

    /** Reused: this runs every tick and the message is small and immediately copied out. */
    private final ESStateBytes buffer = new ESStateBytes(96);

    /**
     * @param session the prediction {@code move} was numbered in — see {@link MoveBatch#session}.
     *                ⚠️ Every move repeated with it must be of that session, or the server takes
     *                an old number for the new session's and drops every request below it: a new
     *                session only ever starts with {@link #forget} ({@code MovementComponent.assumeRole})
     */
    void send(int session, MoveIntent move, Entity entity, MovementComponent mover) {
        recent.addLast(move);
        while (recent.size() > MoveBatch.REDUNDANCY) {
            recent.removeFirst();
        }
        // The position is measured AFTER the simulation, because it is the claim the server compares
        // against its own answer for the same move — and the server reaches its answer by applying
        // the same request and then looking. Measuring before would compare two different moments
        // and disagree by exactly one tick of travel, for ever. The state beside it is measured at
        // the same moment and for the same reason.
        MoveState state = mover.state();
        MoveBatch batch = new MoveBatch(
                session,
                new ArrayList<>(recent),
                entity.getX(),
                entity.getY(),
                entity.getZ(),
                state.yaw,
                state.modeId,
                MoveBatch.trackOf(state),
                MoveBatch.modifiersOf(state),
                mover.baseClaim());
        // ⚠️ Logged HERE and not where the block was attached. A request is numbered twice — the
        // gather counts its own gathers, and what goes on the wire is the backend's tick — so a
        // "sent" line taken at the gather names a sequence the server has never heard of. Read
        // against the server's line it looks like a systematic off-by-one in the protocol, which
        // is exactly how it was misread once.
        if (MoveDebug.logCorrections) {
            var block = move.peek(MontageMoveIntentBlock.TYPE);
            if (block != null && !block.isEmpty()) {
                MoveDebug.montageEvent("client sent", move.seq(), block.op, block.montageRef, block.startPosition);
            }
        }
        buffer.clear();
        batch.write(buffer);
        PacketDistributor.sendToServer(new MovePayloads.Input(buffer.toByteArray()));
    }

    /** Drops the repeat history — the moves in it belong to a session that has ended. */
    void forget() {
        recent.clear();
    }
}

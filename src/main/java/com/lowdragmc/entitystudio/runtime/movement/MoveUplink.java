package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MontageMoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The client half of "tell the server what I did": one message a tick, carrying the last few moves
 * ({@link MoveBatch}).
 *
 * <p>Sent every tick, including ticks where nothing was pressed: silence is a signal ({@code ServerPrediction} stops
 * the body after ten quiet ticks), so a player who let go of everything would read as a client gone from the network.
 *
 * <p>One per predicting mover, not a static helper: it has state (the ring), and a static one would be a table keyed
 * by something, the shape doc 21 removed.
 */
final class MoveUplink {

    /** The last few requests, repeated in every message. */
    private final Deque<MoveIntent> recent = new ArrayDeque<>(MoveBatch.REDUNDANCY);

    /** Reused: this runs every tick and the message is copied out immediately. */
    private final ESStateBytes buffer = new ESStateBytes(96);

    /**
     * @param session the prediction {@code move} was numbered in ({@link MoveBatch#session}). Every move repeated with
     *                it must be of that session, or the server takes an old number for the new session's and drops
     *                every request below it; so a new session only starts with {@link #forget}
     *                ({@code MovementComponent.assumeRole})
     * @param entity  the body {@code mover} moves: the player's own, or the vehicle they steer, which the message
     *                names as such ({@link MovePayloads#VEHICLE})
     */
    void send(int session, MoveIntent move, Entity entity, MovementComponent mover) {
        recent.addLast(move);
        while (recent.size() > MoveBatch.REDUNDANCY) {
            recent.removeFirst();
        }
        // Measured after the simulation, as the server measures its own answer for the same move; measuring
        // before would disagree by one tick of travel for ever. The state beside it likewise.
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
        // Logged here, not where the block was attached: the gather numbers its own gathers and the wire carries
        // the backend's tick, so a "sent" line at the gather names a sequence the server never heard of and reads
        // as an off-by-one in the protocol.
        if (MoveDebug.logCorrections) {
            var block = move.peek(MontageMoveIntentBlock.TYPE);
            if (block != null && !block.isEmpty()) {
                MoveDebug.montageEvent("client sent", move.seq(), block.op, block.montageRef, block.startPosition);
            }
        }
        buffer.clear();
        batch.write(buffer);
        // a client predicts one body: its own player, or the vehicle that player steers
        byte subject = entity instanceof Player ? MovePayloads.SELF : MovePayloads.VEHICLE;
        PacketDistributor.sendToServer(new MovePayloads.Input(subject, buffer.toByteArray()));
    }

    /** Drops the repeat history — the moves in it belong to a session that has ended. */
    void forget() {
        recent.clear();
    }
}

package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;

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

    void send(MoveIntent move, Entity entity, MovementComponent mover) {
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
        MoveBatch batch = new MoveBatch(new ArrayList<>(recent),
                entity.getX(), entity.getY(), entity.getZ(),
                state.yaw, state.modeId, MoveBatch.trackOf(state));
        buffer.clear();
        batch.write(buffer);
        PacketDistributor.sendToServer(new MovePayloads.Input(buffer.toByteArray()));
    }

    /** Drops the repeat history — the moves in it belong to a session that has ended. */
    void forget() {
        recent.clear();
    }
}

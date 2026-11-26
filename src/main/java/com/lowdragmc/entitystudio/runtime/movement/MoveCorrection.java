package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import net.minecraft.world.entity.Entity;

/**
 * "At the end of your move {@code seq}, you were here, in this state" — the server's movement message to a driving
 * client. The client puts itself back to this and replays every input it has issued since, which it kept.
 *
 * <p>Sent only on disagreement: a correction for a move the client got right costs bandwidth, a rollback, a replay and
 * a visual offset to arrive where the entity already was. Unreal does the same with a tight threshold
 * ({@code MAXPOSITIONERRORSQUARED = 3}: 1.73 cm on a 180 cm character), which {@link #POSITION_TOLERANCE} is derived
 * from.
 *
 * <p>The position is in the state ({@link MoveState}), together with what the body stands on. When it was a world
 * coordinate beside the state, a correction on a moving platform put the body where the boat no longer was.
 *
 * <p>{@code teleport}: the server put the body somewhere itself, after {@code seq} (a command, a pearl, vanilla's
 * {@code ServerGamePacketListenerImpl.teleport}). Taken the same way, since the frames since have to run again from
 * there, but it is not a disagreement: the client could not have known, so it is neither counted nor dropped as
 * already agreed with (what changed may be the velocity alone).
 */
public record MoveCorrection(int seq, byte[] state, boolean teleport) {

    public MoveCorrection(int seq, byte[] state) {
        this(seq, state, false);
    }

    /**
     * How far apart the two ends may be before the server corrects, in blocks. Unreal's fraction of a character's
     * height (0.0096) on a 1.8-block player; one tick of walking is 0.216.
     *
     * <p>Deliberately tight: a loose threshold does not remove corrections, it delays them until the error is large
     * enough to be seen when applied.
     */
    public static final double POSITION_TOLERANCE = 0.017;

    /**
     * Takes the mover rather than its state: the shape a correction is written in belongs to the kind of mover
     * ({@code MovementComponent.moveStateSchema}).
     */
    public static MoveCorrection of(int seq, MovementComponent mover) {
        return new MoveCorrection(seq, MoveStateCodec.write(mover));
    }

    /** The body put somewhere by the server after {@code seq} — see the class. */
    public static MoveCorrection teleportOf(int seq, MovementComponent mover) {
        return new MoveCorrection(seq, MoveStateCodec.write(mover), true);
    }

    /** Positional bytes, for the reason {@link MoveBatch#write} gives. */
    public void write(ESStateOut out) {
        out.i32(seq);
        out.bytes(state, 0, state.length);
        out.bool(teleport);
    }

    public static MoveCorrection read(ESStateIn in) {
        return new MoveCorrection(in.i32(), in.bytes(), in.bool());
    }

    /**
     * Fills {@code snapshot} with what this correction says, leaving the mover and entity as they are for the
     * backend's rollback to compare against ({@link MoveSnapshot#captureEncoded}).
     *
     * @return false when the state could not be decoded ({@link MoveStateCodec#read}); the caller must not roll back
     *         to a snapshot that was never filled in
     */
    public boolean into(MoveSnapshot snapshot, MovementComponent mover, Entity entity) {
        return snapshot.captureEncoded(state, mover, entity);
    }
}

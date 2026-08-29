package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;

/**
 * <b>"At the end of your move {@code seq}, you were here, in this state."</b> The one message the
 * server sends a driving client about movement.
 *
 * <p>Everything a client needs to correct itself and nothing more: the move it names, where that
 * move ended, and the state it ended in. The client puts itself back to this and replays every input
 * it has issued since — which it still has, because it kept them.
 *
 * <p><b>Sent only on disagreement.</b> A correction for a move the client already got right is pure
 * cost: bandwidth on the way out and a rollback, a replay and a visual offset on the way in, all to
 * arrive where the entity already was. Unreal takes the same position and its threshold is
 * remarkably tight — {@code MAXPOSITIONERRORSQUARED = 3}, so 1.73 cm on a character 180 cm tall,
 * which is under one percent of its height. That is not "corrects rarely", it is "corrects on any
 * real divergence", and it is the number {@link #POSITION_TOLERANCE} is derived from.
 *
 * <p>Position lives beside the state rather than inside it, for the reason {@link MoveSnapshot}
 * gives: the world owns a position, and a second copy inside {@link MoveState} could disagree with
 * the first.
 */
public record MoveCorrection(int seq, double x, double y, double z, byte[] state) {

    /**
     * How far apart the two ends may be before the server corrects, in blocks.
     *
     * <p>Unreal's, converted: it allows 1.73 cm on a 180 cm character, which is 0.0096 of its own
     * height. A Minecraft player is 1.8 blocks, so the same fraction is about 0.017 blocks — and one
     * tick of walking is 0.216, so this fires on roughly a twelfth of a tick's worth of divergence.
     *
     * <p>Deliberately not generous. A loose threshold does not remove corrections, it delays them
     * until the error is large enough to be seen when it is finally applied.
     */
    public static final double POSITION_TOLERANCE = 0.017;

    /**
     * ⚠️ Takes the <b>mover</b> rather than its state, because the shape a correction is written in
     * is a property of the kind of mover — see {@code MovementComponent.moveStateSchema}. A dragon's
     * correction carries a dragon's blocks and a character's carries a character's.
     */
    public static MoveCorrection of(int seq, double x, double y, double z, MovementComponent mover) {
        return new MoveCorrection(seq, x, y, z, MoveStateCodec.write(mover));
    }

    /** Positional bytes, for the reason {@link MoveBatch#write} gives. */
    public void write(ESStateOut out) {
        out.i32(seq);
        out.f64(x);
        out.f64(y);
        out.f64(z);
        out.bytes(state, 0, state.length);
    }

    public static MoveCorrection read(ESStateIn in) {
        return new MoveCorrection(in.i32(), in.f64(), in.f64(), in.f64(), in.bytes());
    }

    /**
     * Fills {@code snapshot} with what this correction says, ready to hand to a backend.
     *
     * @return false when the state could not be decoded — see {@link MoveStateCodec#read}. The
     *         caller must not roll back to a snapshot that was never filled in
     */
    public boolean into(MoveSnapshot snapshot, MovementComponent mover,
                        net.minecraft.world.entity.Entity entity) {
        // the entity is moved first and captured second, because a snapshot is "the mover and the
        // entity as they are" — there is no way to say "this state, but at that position" except by
        // putting both in place and taking the picture
        entity.setPos(x, y, z);
        if (!MoveStateCodec.read(state, mover)) {
            return false;
        }
        snapshot.capture(mover, entity);
        return true;
    }
}

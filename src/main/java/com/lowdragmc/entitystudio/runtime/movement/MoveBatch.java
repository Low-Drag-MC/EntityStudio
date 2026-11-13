package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.BaseRef;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import java.util.ArrayList;
import java.util.List;

/**
 * One upstream message: the last few ticks of input, plus where the client thinks it ended up.
 *
 * <p>Several ticks rather than one: with one input per packet, a dropped packet is a tick the server never simulates;
 * it reuses the previous request, diverges and corrects. Unreal bundles for the same reason
 * ({@code FCharacterNetworkMoveDataContainer}: an old, a pending and the new move). Redundant, not incremental: any
 * single message that arrives catches the server up, so nothing has to arrive in order or be acknowledged.
 *
 * <p>The position is a claim, not an instruction. The server never moves anything to it; it is only compared with
 * where the server ended up, and a disagreement past a threshold triggers a correction.
 *
 * <p>{@link #session} says which prediction the moves belong to. A client starts a new one, numbered from zero,
 * whenever its copy begins predicting again, while the server's copy may be the one it always was; so the server
 * starts over when the session does ({@code ServerPrediction.receive}). Without it, a mover switched off and on had
 * every new request taken for an old one already run, and did not move on the server. Unreal resets the numbers when
 * its role set-up binds a proxy's input stream again ({@code BindServerNetRecv_Independent}); nothing tells this
 * server a client started over, so the client says so.
 */
public record MoveBatch(
        int session,
        List<MoveIntent> moves,
        double clientX,
        double clientY,
        double clientZ,
        float clientYaw,
        String clientMode,
        float clientTrack,
        int clientModifiers,
        BaseClaim clientBase) {

    /** {@link #clientTrack} when no montage is carrying the body — Unreal's own sentinel. */
    public static final float NO_TRACK = -1f;

    /** A claim made standing on nothing. */
    public MoveBatch(
            int session,
            List<MoveIntent> moves,
            double clientX,
            double clientY,
            double clientZ,
            float clientYaw,
            String clientMode,
            float clientTrack,
            int clientModifiers) {
        this(
                session,
                moves,
                clientX,
                clientY,
                clientZ,
                clientYaw,
                clientMode,
                clientTrack,
                clientModifiers,
                BaseClaim.NONE);
    }

    /**
     * Where on its base the client says the body ended up: the base and the position in its frame, as the client's
     * state stores it ({@code MoveState.relativeX}). Unreal reconciles on this when both ends stand on the same base:
     * they see the base in different places (a round trip and an interpolation apart), and comparing world positions
     * would correct a body that is exactly where it should be on the deck.
     */
    public record BaseClaim(int kind, long key, int part, double x, double y, double z) {
        public static final BaseClaim NONE = new BaseClaim(BaseRef.NO_KIND, 0L, BaseRef.NO_PART, 0, 0, 0);

        public boolean isNone() {
            return kind == BaseRef.NO_KIND;
        }
    }

    /**
     * Which modifiers {@code state}'s body is under, as one number — what Unreal's
     * {@code FMovementModifierGroup::ShouldReconcile} compares: how many are active and queued and which kinds, in
     * order, nothing about their values.
     *
     * <p>Claimed because a modifier the server queued can be invisible to the position (a turn slowed to nothing moves
     * nobody), so the position claim never disagrees and the predicting client never hears of the stun it is under.
     */
    public static int modifiersOf(MoveState state) {
        var modifiers = state.modifiers;
        int fingerprint = 31 * modifiers.activeCount() + modifiers.queuedCount();
        for (int i = 0; i < modifiers.activeCount(); i++) {
            fingerprint = 31 * fingerprint + modifiers.activeAt(i).type().index();
        }
        for (int i = 0; i < modifiers.queuedCount(); i++) {
            fingerprint = 31 * fingerprint + modifiers.queuedAt(i).type().index();
        }
        return fingerprint;
    }

    /**
     * How far into the montage carrying {@code state}'s body it is, or {@link #NO_TRACK} — Unreal's
     * {@code RootMotionTrackPosition}. Taken from the layered move, not the montage player: this is what movement
     * integrates, and a side not yet handed the montage as a move would report a playhead for travel it is not
     * applying.
     */
    public static float trackOf(MoveState state) {
        for (var move : state.layered.moves()) {
            if (move instanceof MontageRootMotionMove montage) {
                return montage.elapsed;
            }
        }
        return NO_TRACK;
    }

    /** How many ticks of input each message repeats. Three covers two consecutive drops. */
    public static final int REDUNDANCY = 3;

    /** Caps what a hostile client can make the server allocate or loop over. */
    private static final int MAX_MOVES = 16;

    /**
     * Positional bytes, not named NBT — the split doc 20 draws for component state. This goes out every tick a player
     * moves, the most frequent thing this project sends; NBT would spend more bytes on keys than values. Both ends ship
     * together and nothing reads it out of order, so the field order is the schema.
     *
     * <p>The shape header is written once per message, not per move: every move is encoded against the same
     * {@link MoveIntent#schema()}. It is here at all for the reason {@code MoveStateCodec} gives: a request decoded
     * against a schema one field shorter puts a crouch bit into somebody's aim axis with nothing thrown.
     *
     * <p>Seq is a plain {@code i32}, not a varint: it counts up without bound, so a varint saves bytes only for the
     * first minutes of a session. It is outside the schema because it names the request rather than being part of it
     * (see {@link MoveIntent}).
     */
    public void write(ESStateOut out) {
        ESStateSchema<MoveIntent> schema = MoveIntent.schema();
        out.i32(session);
        out.varInt(moves.size());
        out.varInt(schema.size());
        out.i16(schema.digest(schema.size()));
        for (int i = 0; i < moves.size(); i++) {
            MoveIntent move = moves.get(i);
            out.i32(move.seq());
            schema.write(move, schema.allMask(), out);
        }
        out.f64(clientX);
        out.f64(clientY);
        out.f64(clientZ);
        // The rest of what the client ended the move in, and not diagnostics: a position is the result of a
        // simulation, so comparing only it says a divergence happened, never what it was. Unreal sends these
        // beside the location for the same reason: ClientMovementMode (a mode mismatch is an immediate correction
        // in ServerExceedsAllowablePositionError) and RootMotionTrackPosition (a montage's playhead is the body's
        // velocity while one carries it).
        out.f32(clientYaw);
        out.utf(clientMode);
        out.f32(clientTrack);
        out.i32(clientModifiers);
        BaseRef.write(out, clientBase.kind(), clientBase.key(), clientBase.part());
        if (!clientBase.isNone()) {
            out.f64(clientBase.x());
            out.f64(clientBase.y());
            out.f64(clientBase.z());
        }
    }

    /**
     * Reads a message from a client that may be lying.
     *
     * <p>Only the size is bounded here. The values are not checked here on purpose: {@link ServerPrediction#receive}
     * sanitises every request it queues, whoever sent it, so there is one place that trusts nothing rather than one per
     * way in. The position is neither bounded nor sanitised, since it is only compared with the server's own.
     *
     * <p>A count above {@link #MAX_MOVES} is rejected outright, not truncated: truncating would decode the next field
     * from the middle of a move, letting a hostile client choose the position claim. A shape this side does not share
     * is rejected for the same reason: there is no safe number of bytes to skip.
     */
    public static MoveBatch read(ESStateIn in) {
        ESStateSchema<MoveIntent> schema = MoveIntent.schema();
        int session = in.i32();
        int count = in.varInt();
        if (count < 0 || count > MAX_MOVES) {
            return empty();
        }
        int fields = in.varInt();
        short digest = (short) in.i16();
        if (fields != schema.size() || schema.digest(fields) != digest) {
            EntityStudio.LOGGER.error(
                    "[es] a movement request was written against {} fields whose "
                            + "shape this side does not share — dropping it rather than decoding it into "
                            + "the wrong ones",
                    fields);
            return empty();
        }
        List<MoveIntent> moves = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            MoveIntent move = new MoveIntent(in.i32());
            schema.read(move, schema.allMask(), in);
            moves.add(move);
        }
        double x = in.f64(), y = in.f64(), z = in.f64();
        float yaw = in.f32();
        String mode = in.utf();
        float track = in.f32();
        int modifiers = in.i32();
        BaseRef base = BaseRef.read(in);
        BaseClaim claim = base.isNone()
                ? BaseClaim.NONE
                : new BaseClaim(base.kind(), base.key(), base.part(), in.f64(), in.f64(), in.f64());
        return new MoveBatch(session, moves, x, y, z, yaw, mode, track, modifiers, claim);
    }

    /**
     * Nothing asked for, and no position claimed. Safe from a rejected read: the zero position is only compared, an
     * empty move list makes the server reuse its last request (as a dropped packet does), and a batch with no moves
     * never starts a session ({@code ServerPrediction.receive}).
     */
    private static MoveBatch empty() {
        return new MoveBatch(0, List.of(), 0, 0, 0, 0f, "", NO_TRACK, 0);
    }
}

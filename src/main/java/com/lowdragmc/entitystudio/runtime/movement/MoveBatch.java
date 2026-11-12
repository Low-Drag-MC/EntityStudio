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
 * One upstream message: <b>the last few ticks of input, plus where the client thinks it ended up.</b>
 *
 * <p>Several ticks rather than one, and this is the whole reason the class exists. A single input per
 * packet means a dropped packet is a tick the server never simulates — it reuses the previous
 * request, diverges from the client, and corrects. On a connection that drops one percent of packets
 * that is a visible correction every five seconds, for no reason other than the wire. Unreal bundles
 * for exactly this ({@code FCharacterNetworkMoveDataContainer} carries an old move, a pending move
 * and the new one), and the cost here is about a hundred bytes a tick on one entity.
 *
 * <p>Redundant, not incremental: every message carries the newest input <i>and</i> the previous ones,
 * so any single message that arrives is enough to catch the server up. Nothing has to arrive in
 * order and nothing has to be acknowledged.
 *
 * <p><b>The position is a claim, not an instruction.</b> The server never moves anything to it. It is
 * compared against where the server itself ended up, and a disagreement past a threshold is what
 * triggers a correction — which is the only use a server may make of a number a client chose.
 *
 * <p><b>{@link #session} says which prediction the moves belong to.</b> A client starts a new one
 * whenever its copy begins predicting again — a new history, numbered from zero — while the server's
 * copy may well be the one it always was. The numbers only mean anything within a session, so the
 * server starts over when the session does ({@code ServerPrediction.receive}); without it a mover
 * switched off and on again had every request of its new session taken for one of the old session's
 * already run — measured, a driver walking a second and a half on its own screen moved 0.0 blocks on
 * the server. Unreal starts the numbers over on the server whenever it binds a proxy's input stream
 * again ({@code BindServerNetRecv_Independent} sets {@code LastConsumedFrame} and
 * {@code LastRecvFrame} back to none, {@code NetworkPredictionWorldManager.h:476-477}), which its
 * role set-up does; nothing tells this server's copy a client started over, so the client says so.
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
     * <b>Where on its base the client says the body ended up</b> — the base and the position in its frame, as the
     * client's state stores it ({@code MoveState.relativeX}). Unreal reconciles on this when both ends stand on the
     * same base: the two see the base in different places (a round trip, an interpolation apart), and comparing world
     * positions would correct a body that is exactly where it should be on the deck.
     */
    public record BaseClaim(int kind, long key, int part, double x, double y, double z) {
        public static final BaseClaim NONE = new BaseClaim(BaseRef.NO_KIND, 0L, BaseRef.NO_PART, 0, 0, 0);

        public boolean isNone() {
            return kind == BaseRef.NO_KIND;
        }
    }

    /**
     * <b>Which modifiers {@code state}'s body is under</b>, as one number — what Unreal's
     * {@code FMovementModifierGroup::ShouldReconcile} compares: how many are active and queued, and
     * which kinds, in order, and nothing about their values ({@code MovementModifier.cpp:554-583}).
     *
     * <p>⚠️ Why it is claimed at all: a modifier the server queued is invisible to the position — a
     * turn slowed to nothing moves nobody — so a claim of where the body is never disagrees, and the
     * client predicting it never hears of the stun it is under.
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
     * How far into the montage that is carrying {@code state}'s body it is, or {@link #NO_TRACK}.
     *
     * <p>Unreal's {@code RootMotionTrackPosition}. Taken from the layered move rather than from the
     * montage player because <b>this</b> is the number movement actually integrates: the player's
     * playhead drives the pose, and a side that has not been handed the montage as a <i>move</i> yet
     * would report a playhead for travel it is not applying.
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
     * Positional bytes, not named NBT — the same split doc 20 draws for component state.
     *
     * <p>This message goes out <b>every tick a player is moving</b>, which makes it the most
     * frequent thing this project sends. NBT would spend a key per field per move: {@code "s"},
     * {@code "f"}, {@code "t"}… on six fields times three redundant moves, which is more bytes of
     * key than of value. Nothing needs to read it out of order, nothing needs to merge two of them,
     * and both ends ship together — so the field order <i>is</i> the schema.
     *
     * <p><b>The shape header is written once per message, not once per move.</b> Every move in a
     * batch is encoded against the same {@link MoveIntent#schema()}, so repeating the description
     * three times would be three copies of an answer that cannot differ. It is here at all for the
     * reason {@code MoveStateCodec} states: both ends run the same build but do not necessarily load
     * the same classes at the same moment, and a request decoded against a schema one field shorter
     * puts a crouch bit into somebody's aim axis with nothing thrown.
     *
     * <p>Seq is a plain {@code i32} rather than a varint: it counts up without bound, so the varint
     * saves three bytes for the first few minutes of a session and costs one for ever after. It is
     * also the one thing outside the schema, because it names the request rather than being part of
     * it — see {@link MoveIntent}.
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
        // ⚠️⚠️ The rest of what the client ended the move in, and it is not diagnostics: a position
        // is the RESULT of a simulation, so two sides that disagree about where the body is have
        // already disagreed about something upstream, and comparing only the result says a
        // divergence happened without ever saying what it was. Unreal sends exactly these beside the
        // location for the same reason — {@code ClientMovementMode} (a mode mismatch is an immediate
        // correction there, {@code ServerExceedsAllowablePositionError}) and
        // {@code RootMotionTrackPosition}, because a montage's playhead IS the body's velocity while
        // one is carrying it.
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
     * Reads a message that arrived over the network from a client that may be lying.
     *
     * <p>What is bounded <b>here</b> is the size: a move count this method will allocate and loop
     * over. What the numbers are worth is not checked here, and deliberately —
     * {@link ServerPrediction#receive} sanitises every request it queues, whoever sent it, so there
     * is one place that trusts nothing rather than one place per way in. Doing it here as well was
     * how a test that built a message directly got a NaN all the way into the solver.
     *
     * <p>The position is neither bounded nor sanitised, because nothing acts on it: it is only ever
     * compared against a position the server computed itself.
     *
     * <p>A declared count larger than {@link #MAX_MOVES} is <b>rejected outright</b> rather than
     * truncated. Truncating would leave the rest of the buffer unread and the next field would be
     * decoded from the middle of a move — a hostile client could then choose what the position
     * claim came out as. A shape this side does not share is rejected the same way and for the same
     * reason: there is no safe number of bytes to skip when you do not know how wide a move is.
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
     * Nothing asked for, and no position claimed.
     *
     * <p>Safe to hand back from a rejected read because a zero position is only ever <i>compared</i>
     * against the server's own, and an empty move list makes the server reuse the last request it
     * accepted — which is what a dropped packet already does. Its session means nothing: a batch
     * with no moves in it never starts one ({@code ServerPrediction.receive}).
     */
    private static MoveBatch empty() {
        return new MoveBatch(0, List.of(), 0, 0, 0, 0f, "", NO_TRACK, 0);
    }
}

package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;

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
 */
public record MoveBatch(List<MoveIntent> moves, double clientX, double clientY,
                        double clientZ) {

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
     * <p>Seq is a plain {@code i32} rather than a varint: it counts up without bound, so the varint
     * saves three bytes for the first few minutes of a session and costs one for ever after.
     */
    public void write(ESStateOut out) {
        out.varInt(moves.size());
        for (int i = 0; i < moves.size(); i++) {
            MoveIntent move = moves.get(i);
            out.i32(move.seq());
            out.f32(move.forward());
            out.f32(move.strafe());
            out.f32(move.yaw());
            out.f32(move.pitch());
            out.f32(move.orientationYaw());
            out.varInt(move.flags());
        }
        out.f64(clientX);
        out.f64(clientY);
        out.f64(clientZ);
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
     * claim came out as.
     */
    public static MoveBatch read(ESStateIn in) {
        int count = in.varInt();
        if (count < 0 || count > MAX_MOVES) {
            return new MoveBatch(List.of(), 0, 0, 0);
        }
        List<MoveIntent> moves = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            moves.add(new MoveIntent(in.i32(), in.f32(), in.f32(), in.f32(), in.f32(), in.f32(),
                    in.varInt()));
        }
        return new MoveBatch(moves, in.f64(), in.f64(), in.f64());
    }
}

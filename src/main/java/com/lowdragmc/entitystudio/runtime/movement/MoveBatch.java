package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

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

    private static final String MOVES = "m";
    private static final String SEQ = "s";
    private static final String FORWARD = "f";
    private static final String STRAFE = "t";
    private static final String YAW = "y";
    private static final String PITCH = "p";
    private static final String FLAGS = "b";
    private static final String X = "x";
    private static final String Y = "cy";
    private static final String Z = "z";

    /** Caps what a hostile client can make the server allocate or loop over. */
    private static final int MAX_MOVES = 16;

    public CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (MoveIntent move : moves) {
            CompoundTag one = new CompoundTag();
            one.putInt(SEQ, move.seq());
            one.putFloat(FORWARD, move.forward());
            one.putFloat(STRAFE, move.strafe());
            one.putFloat(YAW, move.yaw());
            one.putFloat(PITCH, move.pitch());
            one.putInt(FLAGS, move.flags());
            list.add(one);
        }
        tag.put(MOVES, list);
        tag.putDouble(X, clientX);
        tag.putDouble(Y, clientY);
        tag.putDouble(Z, clientZ);
        return tag;
    }

    /**
     * Reads a message that arrived over the network from a client that may be lying.
     *
     * <p>What is bounded <b>here</b> is the size: a move count this method will allocate and loop
     * over. What the numbers are worth is not checked here, and deliberately — {@code ESPossession}
     * sanitises every request it queues, whoever sent it, so there is one place that trusts nothing
     * rather than one place per way in. Doing it here as well was how a test that built a message
     * directly got a NaN all the way into the solver.
     *
     * <p>The position is neither bounded nor sanitised, because nothing acts on it: it is only ever
     * compared against a position the server computed itself.
     */
    public static MoveBatch read(CompoundTag tag) {
        ListTag list = tag.getList(MOVES, Tag.TAG_COMPOUND);
        List<MoveIntent> moves = new ArrayList<>(Math.min(list.size(), MAX_MOVES));
        for (int i = 0; i < list.size() && moves.size() < MAX_MOVES; i++) {
            CompoundTag one = list.getCompound(i);
            moves.add(new MoveIntent(one.getInt(SEQ), one.getFloat(FORWARD),
                    one.getFloat(STRAFE), one.getFloat(YAW), one.getFloat(PITCH),
                    one.getInt(FLAGS)));
        }
        return new MoveBatch(moves, tag.getDouble(X), tag.getDouble(Y), tag.getDouble(Z));
    }
}

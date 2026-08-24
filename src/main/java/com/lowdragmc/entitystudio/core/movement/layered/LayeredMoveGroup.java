package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;

import java.util.ArrayList;
import java.util.List;

/**
 * The layered moves one mover is running — <b>part of its state, and therefore part of its
 * rollback</b>.
 *
 * <p>Unreal's {@code FLayeredMoveGroup}. Lives on {@link MoveState}, so it is captured by every
 * snapshot, restored by every correction, saved with the entity and replicated to watchers without
 * anything else having to know it exists. That is the entire reason the type is shaped this way; see
 * {@link LayeredMove} for what the two-line alternative could not do.
 *
 * <p><b>Mixing follows Unreal's order</b>: every active move generates its contribution, they are
 * combined into one, and the movement mode is asked afterwards — or not at all, when the combination
 * is {@link MoveMixMode#OVERRIDE_ALL}. Doing it the other way round would mean a move that overrides
 * everything still paid for the mode's proposal, and — worse — that a mode which requested a
 * transition could hand the tick away before the override was seen.
 *
 * <p><b>Bounded.</b> {@link #MAX_MOVES} of them. A group that grew without limit would be a wire
 * message that grew without limit, on a channel that sends it whenever any byte changes; and a
 * mover accumulating hundreds of shoves is a bug upstream that should present as a dropped move
 * rather than as a network stall.
 */
public final class LayeredMoveGroup {

    /**
     * How many moves one mover may run at once.
     *
     * <p>Eight. Enough for every combination anyone has described — a knockback while a montage
     * plays while a wind volume pushes — and small enough that the whole group fits comfortably in
     * one delta.
     */
    public static final int MAX_MOVES = 8;

    private final List<LayeredMove> moves = new ArrayList<>(2);

    /** Reused across ticks: the mixing scratch, so a per-tick path allocates nothing. */
    private final ProposedMove scratch = new ProposedMove();

    /**
     * Where one move's payload is built before its length is known.
     *
     * <p>Per group rather than per call: serialising happens on the publish path, once per changed
     * mover per tick, and a fresh buffer each time would allocate for every mover in a crowd. Not
     * static — {@code ESStateSync} runs on the server thread while a save can run on another.
     */
    private final ESStateBytes payload = new ESStateBytes(32);

    public boolean isEmpty() {
        return moves.isEmpty();
    }

    public int size() {
        return moves.size();
    }

    public List<LayeredMove> moves() {
        return moves;
    }

    /**
     * Starts a move.
     *
     * <p>Dropped rather than queued when the group is full: see {@link #MAX_MOVES}. The oldest is
     * <b>not</b> evicted — a move that has been running is one whose effect is already visible, and
     * cancelling it to make room for a new shove would be a visible teleport rather than a missing
     * one.
     *
     * @return false when the group was full and the move was refused
     */
    public boolean add(LayeredMove move) {
        if (moves.size() >= MAX_MOVES) {
            return false;
        }
        moves.add(move);
        return true;
    }

    public void clear() {
        moves.clear();
    }

    /** Ends every move of a kind. What a cancel is. */
    public boolean cancel(LayeredMoveType<?> type) {
        return moves.removeIf(move -> move.type() == type);
    }

    /**
     * Runs every move for one slice and combines them into {@code out}.
     *
     * <p>Finished moves are dropped <b>before</b> generating, so a move whose duration expired last
     * tick contributes nothing this one, and {@code elapsed} is advanced <b>after</b>, so a
     * zero-duration move gets exactly the one tick it asked for.
     *
     * @return the mix mode of the combination, or null when nothing contributed
     */
    public MoveMixMode generate(MoveState state, MoveInput input, MoveEnv env,
                                MoveSettings settings, ProposedMove out) {
        moves.removeIf(LayeredMove::isFinished);
        if (moves.isEmpty()) {
            return null;
        }
        MoveMixMode combined = null;
        for (int i = 0; i < moves.size(); i++) {
            LayeredMove move = moves.get(i);
            scratch.reset();
            boolean contributed = move.generateMove(state, input, env, settings, scratch);
            move.elapsed += input.dt;
            if (!contributed) {
                continue;
            }
            combined = mix(move.mixMode, combined, out);
        }
        return combined;
    }

    /**
     * Folds one contribution into the running combination — <b>Unreal's rule, transcribed</b>.
     *
     * <p>{@code UMovementMixer::MixLayeredMove}, and the one part that is not obvious is worth
     * stating: an <b>additive move is skipped entirely</b> once an override is in the combination,
     * rather than being added on top of it. So a wind volume does not nudge a body that is being
     * knocked back — the shove is the answer, not a starting point.
     *
     * <p>An override, conversely, discards whatever the additives had accumulated. Between the two
     * rules the result does not depend on the order two unrelated systems happened to queue their
     * moves, which is the property that matters and the one a running-total implementation quietly
     * lacks.
     *
     * <p>⚠️ <b>Override versus override is last-one-wins here, and Unreal breaks the tie by an
     * explicit {@code Priority} field.</b> Not copied, because nothing in this project has two
     * overrides at once to have an opinion about; when something does, the answer is a priority on
     * {@link LayeredMove} rather than a different mixing rule.
     */
    private MoveMixMode mix(MoveMixMode mode, MoveMixMode combined, ProposedMove out) {
        boolean alreadyOverridden = combined != null && combined.overridesVelocity();
        if (mode == MoveMixMode.ADDITIVE_VELOCITY) {
            if (alreadyOverridden) {
                return combined;   // skipped, not layered on top — see the note above
            }
            // `out` was reset before the first contribution, so adding is right for that one too
            out.velocity.add(scratch.velocity);
            out.angularYaw += scratch.angularYaw;
            out.angularPitch += scratch.angularPitch;
            out.angularRoll += scratch.angularRoll;
            if (scratch.requestedMode != null) {
                out.requestMode(scratch.requestedMode, scratch.remainingDt);
            }
            return combined == null ? mode : combined;
        }

        out.velocity.set(scratch.velocity);
        if (mode.overridesEverything()) {
            out.angularYaw = scratch.angularYaw;
            out.angularPitch = scratch.angularPitch;
            out.angularRoll = scratch.angularRoll;
        }
        if (scratch.requestedMode != null) {
            out.requestMode(scratch.requestedMode, scratch.remainingDt);
        }
        return mode;
    }

    // ---- state ----

    /** Replaces the contents with an independent copy of {@code other}'s. See {@link LayeredMove#copy}. */
    public void copyFrom(LayeredMoveGroup other) {
        moves.clear();
        for (int i = 0; i < other.moves.size(); i++) {
            moves.add(other.moves.get(i).copy());
        }
    }

    /**
     * <b>By index — the wire form.</b>
     *
     * <p>Both ends run the same build with the same mods, so the id ordering is agreed and sending
     * names would be paying to say what the receiver knows. A frame length per move so that a
     * receiver which lacks a kind can skip exactly that move rather than losing the rest of them.
     */
    public void write(ESStateOut out) {
        out.varInt(moves.size());
        for (int i = 0; i < moves.size(); i++) {
            LayeredMove move = moves.get(i);
            out.varInt(move.type().index());
            writePayload(move, out);
        }
    }

    public void read(ESStateIn in) {
        moves.clear();
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            int index = in.varInt();
            byte[] raw = in.bytes();
            LayeredMoveType<?> type = LayeredMoves.byIndex(index);
            if (type == null || moves.size() >= MAX_MOVES) {
                // Skipped rather than fatal: the frame told us its length precisely so the rest of
                // the group still decodes. But said out loud, because an unresolved index is a bug
                // now that LayeredMoves.bootstrap guarantees both ends registered the same list —
                // and the one time it happened silently, a server spent two seconds sending a push
                // that the client discarded on arrival with nothing to show for it.
                warnDropped(index);
                continue;
            }
            LayeredMove move = type.create();
            move.read(ESStateBytes.reading(raw));
            moves.add(move);
        }
    }

    /** The id form, for a save that may be opened by a build with a different set of mods. */
    public void writeIds(ESStateOut out) {
        out.varInt(moves.size());
        for (int i = 0; i < moves.size(); i++) {
            LayeredMove move = moves.get(i);
            out.utf(move.type().id());
            writePayload(move, out);
        }
    }

    public void readIds(ESStateIn in) {
        moves.clear();
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            String id = in.utf();
            byte[] raw = in.bytes();
            LayeredMoveType<?> type = LayeredMoves.byId(id);
            if (type == null || moves.size() >= MAX_MOVES) {
                continue;
            }
            LayeredMove move = type.create();
            move.read(ESStateBytes.reading(raw));
            moves.add(move);
        }
    }

    /**
     * Said once per index, not once per packet: a mismatch repeats every correction, and a log line
     * twenty times a second is a log nobody reads.
     */
    private static final java.util.Set<Integer> WARNED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static void warnDropped(int index) {
        if (WARNED.add(index)) {
            System.err.println("[es] a layered move of wire index " + index + " was dropped: this "
                    + "side has " + LayeredMoves.sorted().size() + " kind(s) registered. Either "
                    + "LayeredMoves.bootstrap() did not run, or a kind was added without being "
                    + "listed there.");
        }
    }

    /** One move's bytes, length-prefixed, so a receiver that lacks its kind can skip exactly it. */
    private void writePayload(LayeredMove move, ESStateOut out) {
        payload.clear();
        move.write(payload);
        byte[] bytes = payload.toByteArray();
        out.bytes(bytes, 0, bytes.length);
    }

    @Override
    public String toString() {
        if (moves.isEmpty()) {
            return "[]";
        }
        StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < moves.size(); i++) {
            LayeredMove move = moves.get(i);
            out.append(i == 0 ? "" : ", ").append(move.type().id())
                    .append('(').append(move.mixMode).append(' ')
                    .append(String.format("%.2f/%.2f", move.elapsed, move.duration)).append(')');
        }
        return out.append(']').toString();
    }
}

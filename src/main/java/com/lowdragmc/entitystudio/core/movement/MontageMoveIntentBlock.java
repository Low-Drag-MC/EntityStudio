package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;

/**
 * "Start (or stop) carrying this montage's root motion, from this tick" — a montage's travel entering the simulation
 * the way a jump does, as part of the request, so both ends of the connection queue the same
 * {@link com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove} on the same tick.
 *
 * <p>Not queued where the montage starts, as it once was: the owner's predicting client queued its move the frame its
 * montage started, the server when the {@code Play Montage} RPC arrived k ticks later, so the server's body ran k
 * ticks of the clip behind the owner's for the whole montage. A fast section put that past the correction tolerance,
 * and the correction dragged the owner back. Unreal's CharacterMovementComponent has the same skew and answers it
 * after the fact ({@code ClientAdjustRootMotionPosition_Implementation}: "not much we can do there unfortunately, just
 * jump to server's track position"), hiding the jump under network smoothing.
 *
 * <p>Mover 2.0's shape has no skew to hide: a layered move the owner decides on is part of the input command
 * ({@code FMoverInputCmdContext}'s collection, beside the jump bits), and the server queues it when it simulates that
 * input, the same simulation tick the owner queued it on. This block is that. The montage itself still plays through
 * its RPC (notifies, replication and section corrections unchanged); only the travel rides the request.
 *
 * <p>It carries everything a mover needs to build the move without asking the montage player: the asset by reference,
 * where in it the travel starts and how fast it plays (the asset's length and the model scale are looked up on
 * arrival: both ends hold the same asset and tree). And the {@link #predictionKey} of its play, which a server holds a
 * START to: its own play under that key, not the client's word, says which montage, how fast and from where. An
 * {@link #op} of {@link #START} replaces whatever montage move is running (a section jump re-anchors by sending another
 * START at the new position); {@link #CANCEL} ends it, which is what a montage ending sends, interrupted or run out
 * (it ends where its section chain ends, not where the asset does).
 *
 * <p>One request carries at most one of these: two decisions in one tick resolve last-writer-wins, right for the one
 * sequence that happens (a montage interrupted by the next one's play sends CANCEL then START, and START cancels first
 * anyway).
 *
 * <p>What was asked for, not what happened: no instance id and no elapsed time, because a replay has to reproduce the
 * tick from the request alone.
 */
public final class MontageMoveIntentBlock implements MoveIntentBlock {

    /** Nothing asked this tick — what the shared defaults say. */
    public static final int NONE = 0;
    /** Queue the move described here, replacing any montage move already running. */
    public static final int START = 1;
    /** End the montage move, whatever it was. */
    public static final int CANCEL = 2;

    /** {@link Montage#MAX_LENGTH}: no montage is longer, and a position past this is a corrupt or hostile packet. */
    public static final float MAX_POSITION = Montage.MAX_LENGTH;
    /** Play rates a montage editor lets an author type, with room to spare. */
    public static final float MAX_RATE = 16f;
    /**
     * An asset reference longer than this is not one — room for a clip played as a montage, whose reference is the
     * clip's and its recipe ({@code DynamicMontage.ref}).
     */
    public static final int MAX_REF_LENGTH = 512;

    /**
     * All of it travels, for the reason {@link CharacterIntentBlock#SCHEMA} gives: a request has one channel and the
     * server has to reproduce a simulation the client already ran.
     */
    public static final ESStateSchema<MontageMoveIntentBlock> SCHEMA = ESStateSchema.<MontageMoveIntentBlock>builder()
            .varInt("op", ESStateField.NET, b -> b.op, (b, v) -> b.op = v)
            .utf("montageRef", ESStateField.NET, b -> b.montageRef, (b, v) -> b.montageRef = v)
            .f32("startPosition", ESStateField.NET, b -> b.startPosition, (b, v) -> b.startPosition = v)
            .f32("playRate", ESStateField.NET, b -> b.playRate, (b, v) -> b.playRate = v)
            .f32("fadeOut", ESStateField.NET, b -> b.fadeOut, (b, v) -> b.fadeOut = v)
            .varInt("predictionKey", ESStateField.NET, b -> b.predictionKey, (b, v) -> b.predictionKey = v)
            .varInt(
                    "mixMode",
                    ESStateField.NET,
                    b -> b.mixMode.ordinal(),
                    (b, v) -> b.mixMode = ordinal(MoveMixMode.values(), v, MoveMixMode.OVERRIDE_ALL))
            .varInt(
                    "turn",
                    ESStateField.NET,
                    b -> b.turn.ordinal(),
                    (b, v) -> b.turn = ordinal(RootMotionTurn.values(), v, RootMotionTurn.MOVER_SETTING))
            .build();

    private static <E extends Enum<E>> E ordinal(E[] values, int ordinal, E otherwise) {
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : otherwise;
    }

    public static final MoveIntentBlockType<MontageMoveIntentBlock> TYPE =
            MoveIntentBlocks.register("es:montage_move", MontageMoveIntentBlock::new, SCHEMA);

    /**
     * This request's slice, or the shared defaults when it carries none — read only, as {@link CharacterIntentBlock#of}
     * says.
     */
    public static MontageMoveIntentBlock of(MoveIntent intent) {
        MontageMoveIntentBlock block = intent.peek(TYPE);
        return block == null ? TYPE.defaults() : block;
    }

    /** {@link #NONE}, {@link #START} or {@link #CANCEL}. */
    public int op;
    /** The montage asset, by the reference both ends resolve. Empty unless {@link #op} is START. */
    public String montageRef = "";
    /** Seconds into the montage the travel starts from — the playhead when the decision was made. */
    public float startPosition;
    /** The montage's play rate; the move reads the asset at this speed. */
    public float playRate = 1f;

    /**
     * How long a cancelled montage's travel takes to fade, seconds — the blend-out the cut itself named, not the
     * asset's.
     *
     * <p>A cut montage stops moving the body as it fades, as in Unreal, and that matters both ways: {@code PhysWalking}
     * skips {@code CalcVelocity} while {@code HasAnimRootMotion()}, true while a blending-out montage still has weight,
     * so the attack keeps owning the body instead of the movement keys grabbing it mid-animation; and the contribution
     * is scaled by that weight, so the travel fades with the picture rather than stopping dead under it. Both failures
     * were seen: at full strength through the blend, the tail of a dodge snapped back into a body already walking;
     * ended at the cut, the animation jumped to walking without interpolation and the walking keys took the body while
     * the attack was still on screen.
     *
     * <p>It travels because it is the cut's number and another caller may use another, and because the move fades on
     * its own replicated clock rather than by asking the mesh how much weight is left, which the two ends answer
     * differently.
     */
    public float fadeOut;

    /**
     * The play this travel belongs to — the montage's prediction key, the one its {@code Play Montage} made and its
     * Server RPC carried up, so the server's own play of the same montage has it too
     * ({@code MontagePlayer.instanceByPredictionKey}).
     *
     * <p>Lets the server check a START against what it is playing itself rather than take the client's word: the
     * montage, how fast and from where ({@code MontageClaims}). 0 on a START is a play nobody predicted, which a client
     * never sends travel for.
     */
    public int predictionKey;

    /**
     * How the play mixes its travel in and whether the mode may still turn the body under it — see
     * {@link RootMotionMix}. On the request because a replay has only the request to go on; a server
     * holds it to its own play, as it does the rate.
     */
    public MoveMixMode mixMode = MoveMixMode.OVERRIDE_ALL;

    public RootMotionTurn turn = RootMotionTurn.MOVER_SETTING;

    /** {@link #mixMode} and {@link #turn} together. */
    public RootMotionMix mix() {
        return new RootMotionMix(mixMode, turn);
    }

    public boolean isStart() {
        return op == START;
    }

    public boolean isCancel() {
        return op == CANCEL;
    }

    /** Whether this block asks for nothing — a fresh one, or one a request never carried. */
    public boolean isEmpty() {
        return op == NONE;
    }

    /** Fills this in as a START of the play made under {@code key}, mixed in the default way. */
    public MontageMoveIntentBlock start(String ref, float position, float rate, int key) {
        return start(ref, position, rate, key, RootMotionMix.DEFAULT);
    }

    /** Fills this in as a START of the play made under {@code key}, mixed in as that play says. */
    public MontageMoveIntentBlock start(String ref, float position, float rate, int key, RootMotionMix mix) {
        op = START;
        montageRef = ref == null ? "" : ref;
        startPosition = position;
        playRate = rate;
        fadeOut = 0f;
        predictionKey = key;
        mixMode = mix.mixMode();
        turn = mix.turn();
        return this;
    }

    /** Fills this in as a CANCEL of whatever montage travel is running. */
    public MontageMoveIntentBlock cancel() {
        return cancel("");
    }

    /** A CANCEL that lets the travel fade over {@code fade} seconds — see {@link #fadeOut}. */
    public MontageMoveIntentBlock cancel(String ref, float fade) {
        cancel(ref);
        fadeOut = Math.max(0f, fade);
        return this;
    }

    /**
     * Fills this in as a CANCEL of one named montage's travel.
     *
     * <p>A cancel naming nothing ends whatever is running, often no longer what the sender meant: a montage cut short
     * by its own cancel window reports its end a tick or more after the montage that cut it started, so the dodge's
     * exit ended the attack's travel. It did so identically on both ends, so no correction showed it: the player just
     * walked through their own attack. Named, a late exit is a no-op. {@code ""} still means "whatever is running",
     * for a caller that means that.
     */
    public MontageMoveIntentBlock cancel(String ref) {
        op = CANCEL;
        montageRef = ref == null ? "" : ref;
        startPosition = 0f;
        playRate = 1f;
        fadeOut = 0f;
        predictionKey = 0;
        mixMode = MoveMixMode.OVERRIDE_ALL;
        turn = RootMotionTurn.MOVER_SETTING;
        return this;
    }

    @Override
    public void copyFrom(MoveIntentBlock other) {
        MontageMoveIntentBlock o = (MontageMoveIntentBlock) other;
        op = o.op;
        montageRef = o.montageRef;
        startPosition = o.startPosition;
        playRate = o.playRate;
        fadeOut = o.fadeOut;
        predictionKey = o.predictionKey;
        mixMode = o.mixMode;
        turn = o.turn;
    }

    @Override
    public boolean matches(MoveIntentBlock other) {
        return other instanceof MontageMoveIntentBlock o
                && op == o.op
                && montageRef.equals(o.montageRef)
                && startPosition == o.startPosition
                && playRate == o.playRate
                && predictionKey == o.predictionKey
                && mixMode == o.mixMode
                && turn == o.turn;
    }

    /** A START or CANCEL is asked on the tick it is sent: run on again, it would start the move over. */
    @Override
    public boolean once() {
        return op != NONE;
    }

    @Override
    public void reset() {
        op = NONE;
        montageRef = "";
        startPosition = 0f;
        playRate = 1f;
        fadeOut = 0f;
        predictionKey = 0;
        mixMode = MoveMixMode.OVERRIDE_ALL;
        turn = RootMotionTurn.MOVER_SETTING;
    }

    /**
     * An op that is not one of the three asks for nothing; a reference that cannot be one drops the START with it (a
     * move with no asset never binds, and a START that binds nothing would still cancel what was running); the numbers
     * are clamped, and a NaN is discarded rather than clamped, for the reason {@link CharacterIntentBlock#sanitise}
     * gives.
     */
    @Override
    public void sanitise() {
        if (op < NONE || op > CANCEL) {
            op = NONE;
        }
        if (montageRef == null || montageRef.length() > MAX_REF_LENGTH) {
            montageRef = "";
        }
        if (op == START && montageRef.isEmpty()) {
            op = NONE;
        }
        startPosition = Float.isFinite(startPosition) ? Math.max(0f, Math.min(MAX_POSITION, startPosition)) : 0f;
        playRate = Float.isFinite(playRate) ? Math.max(-MAX_RATE, Math.min(MAX_RATE, playRate)) : 1f;
    }

    @Override
    public String toString() {
        return switch (op) {
            case START ->
                "MontageMove[start " + montageRef + " @" + startPosition + " x" + playRate
                        + (mixMode == MoveMixMode.OVERRIDE_ALL ? "" : " " + mixMode)
                        + (turn == RootMotionTurn.MOVER_SETTING ? "" : " turning " + turn) + "]";
            case CANCEL -> "MontageMove[cancel]";
            default -> "MontageMove[]";
        };
    }
}

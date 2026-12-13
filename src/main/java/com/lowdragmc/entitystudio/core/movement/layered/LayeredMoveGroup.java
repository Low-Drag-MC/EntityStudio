package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.*;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The layered moves one mover is running — Unreal's {@code FLayeredMoveGroup}. Lives on {@link MoveState}, so it is
 * snapshotted, restored by every correction, saved and replicated without anything else knowing it exists; see
 * {@link LayeredMove} for why that matters.
 *
 * <p>Mixing follows Unreal's order: every active move generates, they are combined, and the movement mode is asked
 * afterwards — or not at all under {@link MoveMixMode#OVERRIDE_ALL}. The other way round, a move that overrides
 * everything would still pay for the mode's proposal, and a mode that requested a transition could hand the tick away
 * before the override was seen.
 *
 * <p>Bounded at {@link #MAX_MOVES}: an unbounded group is an unbounded wire message on a channel that resends it
 * whenever any byte changes, and a mover accumulating hundreds of shoves is a bug upstream that should present as a
 * dropped move rather than a network stall.
 */
public final class LayeredMoveGroup {

    /**
     * Enough for every combination anyone has described (a knockback while a montage plays while a wind volume pushes),
     * small enough that the whole group fits comfortably in one delta.
     */
    public static final int MAX_MOVES = 8;

    private final List<LayeredMove> moves = new ArrayList<>(2);

    /** The mixing scratch, reused so the per-tick path allocates nothing. */
    private final ProposedMove scratch = new ProposedMove();

    /**
     * Where one move's payload is built before its length is known. Per group, not per call: serialising runs on the
     * publish path once per changed mover per tick. Not static: {@code ESStateSync} runs on the server thread while a
     * save can run on another.
     */
    private final ESStateBytes payload = new ESStateBytes(32);

    public boolean isEmpty() {
        return size() == 0;
    }

    public int size() {
        int live = queued.size();
        for (int i = 0; i < moves.size(); i++) {
            if (!moves.get(i).cancelRequested) {
                live++;
            }
        }
        return live;
    }

    /**
     * The moves this group is carrying: running, or queued and about to be; not those whose cancel awaits the flush.
     *
     * <p>Neither the queue nor the cancel mark is a second kind of move; both implement "one door in, one door out"
     * ({@link #add}, {@link #flush}). Whoever queued a move and asks the next instant is asking about their move, not
     * which side of a flush it is on; whoever cancelled one must not be told it is still running (getting that wrong
     * swapped a re-anchored montage for the one it replaced, for a tick).
     *
     * <p>The generate loop wants the running list alone and reads the field directly, after the flush, when the two
     * are the same.
     */
    public List<LayeredMove> moves() {
        if (queued.isEmpty() && !anyCancelled()) {
            return moves;
        }
        List<LayeredMove> all = new ArrayList<>(size());
        for (int i = 0; i < moves.size(); i++) {
            if (!moves.get(i).cancelRequested) {
                all.add(moves.get(i));
            }
        }
        all.addAll(queued);
        return all;
    }

    private boolean anyCancelled() {
        for (int i = 0; i < moves.size(); i++) {
            if (moves.get(i).cancelRequested) {
                return true;
            }
        }
        return false;
    }

    /**
     * Starts a move, at the next flush. Refused when the group is full ({@link #MAX_MOVES}) rather than evicting the
     * oldest: a running move's effect is already visible, and cancelling it to make room would be a visible teleport
     * rather than a missing shove.
     *
     * @return false when the group was full and the move was refused
     */
    public boolean add(LayeredMove move) {
        if (size() >= MAX_MOVES) {
            return false;
        }
        queued.add(move);
        return true;
    }

    /**
     * Waiting to join {@link #moves} at the next flush — Unreal's {@code QueuedMoves}.
     *
     * <p>One door in and one door out. Unreal admits and retires layered moves in one place, {@code FlushMoveArrays},
     * and cancelling there only marks. Ours had two doors out and only the expiry sweep collected the move's
     * {@link FinishVelocity}; {@code cancel} just removed it. So a cut montage (every dodge ended in its own cancel
     * window, every attack cut by the next) left the body coasting on the clip's last velocity — a full block of
     * backwards travel on a dodge whose tail steps back.
     *
     * <p>The fix is not "make both doors remember" but to have one: everything that happens to a running move as it
     * ends happens in {@link #flush}, and nothing else may take a move out of {@link #moves}.
     */
    private final List<LayeredMove> queued = new ArrayList<>(2);

    /**
     * Ends every move: the queued ones never started and simply go; the running ones are marked, so each leaves through
     * {@link #flush} with its {@link FinishVelocity} and is told it ended. Emptying the lists here instead, a cut dash
     * coasted on nothing and its end was never heard.
     *
     * @return whether there was anything to end
     */
    public boolean cancelAll() {
        boolean any = !queued.isEmpty();
        queued.clear();
        for (int i = 0; i < moves.size(); i++) {
            LayeredMove move = moves.get(i);
            if (!move.cancelRequested) {
                move.cancelRequested = true;
                any = true;
            }
        }
        return any;
    }

    /** Ends every move of a kind. */
    public boolean cancel(LayeredMoveType<?> type) {
        // A move not yet started simply goes: it produced nothing, and running it through the flush would hand the
        // body a finish velocity for a move that never moved it. Unreal likewise removes queued moves when the
        // cancel is requested.
        boolean any = queued.removeIf(move -> move.type() == type);
        for (int i = 0; i < moves.size(); i++) {
            LayeredMove move = moves.get(i);
            if (move.type() == type && !move.cancelRequested) {
                move.cancelRequested = true;
                any = true;
            }
        }
        return any;
    }

    /**
     * Ends every move carrying {@code tag} — Unreal's {@code CancelMovesByTag}: a queued one goes at once, a running
     * one is marked and ends at the next flush with its {@link FinishVelocity}, as {@link #cancel(LayeredMoveType)}.
     */
    public boolean cancelByTag(GameplayTag tag, boolean exact) {
        if (tag == null || tag.isNone()) {
            return false;
        }
        boolean any = queued.removeIf(move -> move.hasGameplayTag(tag, exact));
        for (int i = 0; i < moves.size(); i++) {
            LayeredMove move = moves.get(i);
            if (!move.cancelRequested && move.hasGameplayTag(tag, exact)) {
                move.cancelRequested = true;
                any = true;
            }
        }
        return any;
    }

    /** Whether a move running or queued carries {@code tag}. */
    public boolean hasTag(GameplayTag tag, boolean exact) {
        if (activeHasTag(tag, exact)) {
            return true;
        }
        for (int i = 0; i < queued.size(); i++) {
            if (queued.get(i).hasGameplayTag(tag, exact)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a running move carries {@code tag}: what a body holding it means. Not one whose cancel awaits the flush,
     * for {@link #moves}'s reason: it never generates again, and whoever cancelled it must not be told it is there.
     */
    public boolean activeHasTag(GameplayTag tag, boolean exact) {
        for (int i = 0; i < moves.size(); i++) {
            LayeredMove move = moves.get(i);
            if (!move.cancelRequested && move.hasGameplayTag(tag, exact)) {
                return true;
            }
        }
        return false;
    }

    /** Adds the tags the running moves give a body to {@code into}. */
    public void collectActiveTags(GameplayTagContainer into) {
        for (int i = 0; i < moves.size(); i++) {
            LayeredMove move = moves.get(i);
            if (!move.cancelRequested) {
                move.collectGameplayTags(into);
            }
        }
    }

    /**
     * Ends one move — the one handed in, if it is still queued or running.
     *
     * <p>Unlike {@link #cancel(LayeredMoveType)}, the caller says which: by the time something wants the move it
     * queued gone, that move may have been replaced by somebody else's, and ending every move of the kind ends theirs.
     * A server's own copy of a montage, finishing a few ticks after the owner's, did exactly that to the next montage
     * the owner's requests had installed, so the body was carried on one side and walked by the player's keys on the
     * other.
     *
     * <p>By identity, not name or type: two montages can share both, and the question is "is what I queued still the
     * thing running".
     */
    public boolean cancel(LayeredMove move) {
        if (move == null || move.cancelRequested) {
            return false;
        }
        if (queued.remove(move)) {
            return true; // never started: nothing ran, so nothing is left behind
        }
        if (!moves.contains(move)) {
            return false;
        }
        move.cancelRequested = true;
        return true;
    }

    /**
     * Runs every move for one slice and combines them into {@code out}.
     *
     * <p>Finished moves are dropped before generating, so a move that expired last tick contributes nothing this one,
     * and {@code elapsed} is advanced after, so a zero-duration move gets exactly its one tick. Dropping is also where
     * a finished move's {@link FinishVelocity} is collected (see {@link #applyFinishVelocity}).
     *
     * <p>Combined by {@code mixer}, as Unreal's {@code GenerateMixedMove} is handed the mover's
     * {@code UMovementMixer}: how two moves combine is the mover's to decide, not the group's.
     *
     * @param out arrives {@linkplain ProposedMove#reset() blank}; its {@code mixMode} is the
     *            combination's when this returns true
     * @return whether any move contributed — Unreal's {@code bHasLayeredMoveContributions}
     */
    public boolean generate(
            MoveState state,
            MoveInput input,
            MoveEnv env,
            SharedSettings settings,
            MovementMixer mixer,
            ProposedMove out) {
        LayeredMove.Context context = contextOf(state, env, settings);
        flush(state, input, env, settings, context);
        if (moves.isEmpty()) {
            return false;
        }
        mixer.resetMixerState();
        out.mixMode = MoveMixMode.ADDITIVE_VELOCITY; // Unreal starts the combination additive
        boolean contributed = false;
        for (int i = 0; i < moves.size(); i++) {
            LayeredMove move = moves.get(i);
            // The move's first tick, the moment it samples the world (LayeredMove.onStart). Judged by `elapsed`, not
            // a separate "started" flag, because elapsed is already replicated and rolled back: a replay from a
            // snapshot mid-move does not start it again, one from before it ran does. A second flag would be a
            // second thing to keep in step, and rollback is where the two would drift apart.
            if (move.elapsed == 0f) {
                move.onStart(context);
            }
            scratch.reset();
            // the move's own mix mode, which it may change for this tick, as Unreal initialises MoveStep.MixMode
            scratch.mixMode = move.mixMode;
            // MIN_VALUE is a move whose first slice was handed back whole (handBack), which Unreal counts as still
            // the first: no time had passed
            boolean first = move.elapsed <= Float.MIN_VALUE;
            boolean generated = move.generateMove(state, input, env, settings, scratch);
            move.elapsed += input.dt;
            if (!generated) {
                continue;
            }
            scratch.mixMode = mixedAs(move, scratch.mixMode, state, env);
            if (!first) {
                // A preferred mode is honoured on a move's first slice only, as Unreal wipes it after: a move asking
                // every tick means "start me in this mode", and taking it every tick pulled a landed body back into
                // the air.
                scratch.requestedMode = null;
            }
            contributed = true;
            mixer.mixLayeredMove(move, scratch, out);
        }
        return contributed;
    }

    /**
     * The first running move that is a {@code kind}, subclasses included — Unreal's
     * {@code FLayeredMoveGroup::FindActiveMove}, which does not look in the queue.
     */
    @Nullable
    public <T extends LayeredMove> T findActive(Class<T> kind) {
        for (int i = 0; i < moves.size(); i++) {
            if (kind.isInstance(moves.get(i))) {
                return kind.cast(moves.get(i));
            }
        }
        return null;
    }

    /**
     * Takes back the part of a slice the mode did not spend — the solver's call when a mode hands the rest of the tick
     * to another.
     *
     * <p>{@link #generate} advances every move by the whole slice, since nothing yet knows how much the mode will use.
     * A mode that hands half on is followed by a second slice of that half, which advances the moves again; without
     * this, a tick where the mode changed aged every move by one and a half ticks. Unreal cannot make the mistake: a
     * move's age there is the sub-step's start time minus its own, and the sub-step starts {@code SubstepUsedMs} later.
     *
     * <p>Not below the smallest positive float: a move whose first slice was handed back whole has run no time but has
     * started ({@code onStart} has sampled the world), and {@code elapsed == 0} is what starting is judged by. Back to
     * zero, it would start again on the next slice — for a move that commits to a facing, a second, different
     * commitment.
     */
    public void handBack(float seconds) {
        if (!(seconds > 0f)) {
            return;
        }
        for (int i = 0; i < moves.size(); i++) {
            LayeredMove move = moves.get(i);
            move.elapsed = Math.max(Float.MIN_VALUE, move.elapsed - seconds);
        }
    }

    /**
     * The frame handed to {@code onStart}/{@code onEnd}. Rebuilt only when one of the three changes identity — once
     * per mover in practice, not per tick, so the per-tick path allocates nothing.
     */
    private LayeredMove.Context contextOf(MoveState state, MoveEnv env, SharedSettings settings) {
        if (context == null || contextState != state || contextEnv != env || contextSettings != settings) {
            contextState = state;
            contextEnv = env;
            contextSettings = settings;
            context = new LayeredMove.Context() {
                @Override
                public MoveState state() {
                    return contextState;
                }

                @Override
                public MoveEnv env() {
                    return contextEnv;
                }

                @Override
                public SharedSettings settings() {
                    return contextSettings;
                }
            };
        }
        return context;
    }

    private LayeredMove.Context context;
    private MoveState contextState;
    private MoveEnv contextEnv;
    private SharedSettings contextSettings;

    // ---- what a move that just ended asked to leave behind ----
    //
    // Gathered while dropping finished moves at the top of `generate` and consumed by `applyFinishVelocity` later in
    // the same solver step. It never crosses a tick boundary, so it is not replicated and a rollback has nothing to
    // restore (see `copyFrom`).

    private boolean applyResidual;
    /** Whether the move that left the residual was one that kept the mode's vertical velocity. */
    private boolean residualKeepsVertical;

    private final Vector3f residual = new Vector3f();
    private float residualClamp = -1f;
    private boolean residualOverridden;
    private boolean clampOverridden;

    /**
     * The one place a move joins the running list or leaves it — Unreal's {@code FlushMoveArrays}, "clears out any
     * finished or invalid active moves and adds any queued moves to the active moves".
     *
     * <p>Retire first, admit second, as Unreal does: a move queued on the tick another ended is a replacement, and
     * admitting it first would have the two overlap for a slice. Everything a move needs on its way out happens here
     * and only here (see {@link #queued} for what two doors out cost).
     */
    private void flush(
            MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, LayeredMove.Context context) {
        moves.removeIf(move -> {
            // With the frame: a move ending on a rule is asked before anything has generated this tick, so its own
            // cached view is last tick's. See LayeredMove.isFinished(state, input, env, settings).
            if (!move.cancelRequested && !move.isFinished(state, input, env, settings)) {
                return false;
            }
            // Gather, then tell it — Unreal's order for both the cancelled and the finished sweep
            // (GatherResidualVelocitySettings, then EndMove). The simulation reads the FinishVelocity, not anything
            // the hook does, so it is collected first and not from inside the hook.
            if (!handedOver(move)) {
                gatherFinishVelocity(move, state, env);
            }
            move.onEnd(context);
            return true;
        });
        if (!queued.isEmpty()) {
            // onStart is not fired here, unlike Unreal's StartMove on this path: ours keys off `elapsed == 0` in the
            // generate loop, which is replicated and rolled back where a hook fired here would not be.
            moves.addAll(queued);
            queued.clear();
        }
    }

    /** Whether a move queued for this flush takes the body over from {@code ending} ({@link LayeredMove#handsOverTo}). */
    private boolean handedOver(LayeredMove ending) {
        for (int i = 0; i < queued.size(); i++) {
            if (ending.handsOverTo(queued.get(i))) {
                return true;
            }
        }
        return false;
    }

    /**
     * How a move is mixed in {@code state}: as authored, except Unreal's rule that root motion overriding everything
     * leaves the vertical to a body whose state says keep it (falling does, so gravity goes on working). Asked as a
     * move mixes and again as it ends, so the velocity it leaves behind keeps what it kept.
     */
    private static MoveMixMode mixedAs(LayeredMove move, MoveMixMode mix, MoveState state, MoveEnv env) {
        if (mix == MoveMixMode.OVERRIDE_ALL
                && move.hasGameplayTag(MoverTags.ANIM_ROOT_MOTION, false)
                && env.tags.has(state, MoverTags.SKIP_VERTICAL_ANIM_ROOT_MOTION, false)) {
            return MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY;
        }
        return mix;
    }

    /**
     * Collects one finished move's {@link FinishVelocity} — Unreal's {@code GatherResidualVelocitySettings},
     * transcribed. The rules mirror mixing: a move that overrode the velocity while it ran says what is left when it
     * stops, and one that merely added cannot overrule that. Two overriding moves finishing on one tick has no good
     * answer; Unreal takes the last, and so does this.
     */
    private void gatherFinishVelocity(LayeredMove move, MoveState state, MoveEnv env) {
        FinishVelocity finish = move.finish;
        MoveMixMode mix = mixedAs(move, move.mixMode, state, env);
        switch (finish.mode) {
            case MAINTAIN -> {
                // nothing: the velocity the move was producing is the answer, and the mode inherits it
            }
            case SET -> {
                // A move that left the vertical alone while it ran leaves it alone as it ends, or a montage finishing
                // mid-air zeroes the built-up fall speed — the deletion the mix mode exists to prevent, one tick
                // later. Deviates from Unreal, which replaces the whole velocity here.
                // The flag is set inside the branches so it describes the residual actually kept: set before them, an
                // additive move finishing on the tick an overriding one did kept the override's velocity but not its
                // flag.
                if (mix.overridesVelocity()) {
                    residual.set(finish.velocity);
                    residualOverridden = true;
                    residualKeepsVertical = mix.keepsVerticalVelocity();
                } else if (!residualOverridden) {
                    residual.add(finish.velocity);
                    residualKeepsVertical = mix.keepsVerticalVelocity();
                }
                applyResidual = true;
            }
            case CLAMP -> {
                if (mix.overridesVelocity()) {
                    residualClamp = finish.clamp;
                    clampOverridden = true;
                } else if (!clampOverridden) {
                    // "no way to really add clamping", as Unreal's comment puts it, so the tighter wins
                    residualClamp = residualClamp < 0f ? finish.clamp : Math.min(residualClamp, finish.clamp);
                }
            }
        }
    }

    /**
     * Applies what the moves that ended this tick asked to leave behind, and forgets it.
     *
     * <p>After the mode has had its say, and unconditionally: the tick a move ends on is usually one where the group
     * contributes nothing (the move was dropped before generating), so gating this on a layered contribution would
     * fire it only when another move happened to still be running. Unreal applies it in the same place, just before
     * the combined move is executed.
     *
     * <p>{@code delta} is rewritten with the velocity for the reason {@code MovementMixer.mixProposedMoves} gives:
     * {@code simulate} sweeps the delta and assigns the velocity, and a body that moved by one and reported the other
     * has animation and displacement disagreeing.
     *
     * @return whether any move that ended left something behind
     */
    public boolean applyFinishVelocity(ProposedMove out, float dt) {
        boolean applies = applyResidual || residualClamp >= 0f;
        if (applies) {
            if (applyResidual) {
                float keepY = residualKeepsVertical ? out.velocity.y : residual.y;
                out.velocity.set(residual.x, keepY, residual.z);
            }
            if (residualClamp >= 0f) {
                float speed = out.velocity.length();
                if (speed > residualClamp) {
                    out.velocity.mul(residualClamp / speed);
                }
            }
            out.delta.set(out.velocity).mul(dt);
        }
        resetResidual();
        return applies;
    }

    private void resetResidual() {
        applyResidual = false;
        residualKeepsVertical = false;
        residual.zero();
        residualClamp = -1f;
        residualOverridden = false;
        clampOverridden = false;
    }

    // ---- state ----

    /**
     * Replaces the contents with an independent copy of {@code other}'s ({@link LayeredMove#copy}).
     *
     * <p>The pending residual is cleared, not copied: it is produced and consumed inside one {@code MoveSolver.step},
     * so there is none whenever a snapshot can be taken, and a stale one left behind would apply a dead move's parting
     * velocity to a state that never ran it.
     */
    public void copyFrom(LayeredMoveGroup other) {
        moves.clear();
        queued.clear();
        // A move marked cancelled comes too, still marked: it leaves through the next flush, which hands on its
        // FinishVelocity. Dropped here, a replay from a snapshot taken between a cancel and that flush never applied
        // the finish velocity the original tick did. Unreal's group copies its pending cancellations the same way.
        for (int i = 0; i < other.moves.size(); i++) {
            LayeredMove move = other.moves.get(i);
            LayeredMove copy = move.copy();
            copy.cancelRequested = move.cancelRequested;
            moves.add(copy);
        }
        // And the queued ones, which this group is carrying: skipped, a snapshot would lose every move made between
        // one tick's solve and the next. Landed as active because the copy is the state at a tick boundary, when a
        // flush would have admitted them.
        for (int i = 0; i < other.queued.size(); i++) {
            moves.add(other.queued.get(i).copy());
        }
        resetResidual();
    }

    /**
     * By index on the wire, by id on disk ({@link #writeIds}). Both ends of a wire run the same build with the same
     * mods, so the id ordering is agreed and names would say what the receiver knows. A length per move, so a receiver
     * that lacks a kind skips exactly that move rather than losing the rest.
     */
    public void write(ESStateOut out) {
        // What this group is carrying (moves(): queued included, cancelled excluded), not which side of a flush each
        // move is on: a receiver has no flush of its own to run, and a move left out here is one it never hears of.
        List<LayeredMove> all = moves();
        if (out.onDisk()) {
            writeIds(all, out);
            return;
        }
        out.varInt(all.size());
        for (int i = 0; i < all.size(); i++) {
            LayeredMove move = all.get(i);
            out.varInt(move.type().index());
            writePayload(move, out);
        }
    }

    /**
     * Marks a save whose moves are named rather than numbered: a count is never negative, so the two forms are told
     * apart. Saves from before moves carried their tags do not read, and are not kept compatible.
     */
    private static final int NAMED = -1;

    public void read(ESStateIn in) {
        List<LayeredMove> list = moves;
        moves.clear();
        queued.clear();
        int count = in.varInt();
        if (count == NAMED) {
            readIds(in);
            return;
        }
        for (int i = 0; i < count; i++) {
            int index = in.varInt();
            byte[] raw = in.bytes();
            LayeredMoveType<?> type = LayeredMoves.byIndex(index);
            if (type == null || list.size() >= MAX_MOVES) {
                // Skipped, not fatal: the length frame lets the rest of the group decode. But logged, because with
                // LayeredMoves.bootstrap registering the same list on both ends an unknown index is a bug.
                warnDropped(index);
                continue;
            }
            LayeredMove move = type.create();
            move.read(ESStateBytes.reading(raw));
            list.add(move);
        }
    }

    /**
     * The id form, for a save that may be opened with a different set of mods: the wire form on disk loaded a saved
     * dash as another kind once a mod was added or removed between sessions.
     */
    private void writeIds(List<LayeredMove> all, ESStateOut out) {
        out.varInt(NAMED);
        int kept = 0;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).survivesSave()) {
                kept++;
            }
        }
        out.varInt(kept);
        for (int i = 0; i < all.size(); i++) {
            LayeredMove move = all.get(i);
            if (move.survivesSave()) {
                out.utf(move.type().id());
                writePayload(move, out);
            }
        }
    }

    private void readIds(ESStateIn in) {
        List<LayeredMove> list = moves;
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            String id = in.utf();
            byte[] raw = in.bytes();
            LayeredMoveType<?> type = LayeredMoves.byId(id);
            if (type == null || list.size() >= MAX_MOVES) {
                continue;
            }
            LayeredMove move = type.create();
            move.read(ESStateBytes.reading(raw));
            list.add(move);
        }
    }

    /** Once per index, not per packet: a mismatch repeats every correction. */
    private static void warnDropped(int index) {
        WarnOnce.warn(
                "layered-move-index:" + index,
                "a layered move of wire index {} was dropped: this side has {} kind(s) registered. "
                        + "Either LayeredMoves.bootstrap() did not run, or a kind was added without "
                        + "being listed there.",
                index,
                LayeredMoves.sorted().size());
    }

    /**
     * One move's bytes, length-prefixed, so a receiver that lacks its kind can skip exactly it.
     *
     * <p>Built in a buffer bound for wherever {@code out} is: a move writes its tags by this session's table on the
     * wire and by name on disk, and the flag that says which is on the buffer it is handed. One shared wire buffer
     * saved tags as numbers the next load read as other tags.
     */
    private void writePayload(LayeredMove move, ESStateOut out) {
        ESStateBytes buffer = payload;
        if (out.onDisk()) {
            if (diskPayload == null) {
                diskPayload = new ESStateBytes(32).forDisk();
            }
            buffer = diskPayload;
        }
        buffer.clear();
        move.write(buffer);
        byte[] bytes = buffer.toByteArray();
        out.bytes(bytes, 0, bytes.length);
    }

    @Nullable
    private ESStateBytes diskPayload;

    @Override
    public String toString() {
        if (moves.isEmpty()) {
            return "[]";
        }
        StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < moves.size(); i++) {
            LayeredMove move = moves.get(i);
            out.append(i == 0 ? "" : ", ")
                    .append(move.type().id())
                    .append('(')
                    .append(move.mixMode)
                    .append(' ')
                    .append(String.format("%.2f/%.2f", move.elapsed, move.duration));
            if (move.priority != 0) {
                out.append(" p").append(move.priority);
            }
            if (!move.finish.isDefault()) {
                out.append(' ').append(move.finish);
            }
            out.append(')');
        }
        return out.append(']').toString();
    }
}

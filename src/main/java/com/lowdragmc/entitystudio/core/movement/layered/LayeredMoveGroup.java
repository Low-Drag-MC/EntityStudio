package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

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
     * <b>The moves this group is carrying</b>: running, or queued and about to be.
     *
     * <p>⚠️⚠️ Neither the queue nor the cancel mark is a second kind of move — both are how "one
     * door in and one door out" is implemented (see {@link #add} and {@link #flush}). Somebody who
     * queued a move and asks the next instant whether it is there is asking about their move, not
     * about which side of a flush it happens to be on; somebody who cancelled one and asks the same
     * question must not be told it is still running. Getting the second half wrong swapped a
     * re-anchored montage for the one it replaced, for a tick.
     *
     * <p>The generate loop is the one caller that wants the running list alone, and it reads the
     * field directly — after the flush, when the two are the same thing.
     */
    public List<LayeredMove> moves() {
        if (queued.isEmpty() && !anyCancelled()) {
            return moves;
        }
        List<LayeredMove> all = new java.util.ArrayList<>(size());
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
        if (size() >= MAX_MOVES) {
            return false;
        }
        queued.add(move);
        return true;
    }

    /**
     * Waiting to join {@link #moves} at the next flush — Unreal's {@code QueuedMoves}.
     *
     * <p>⭐⭐⭐ <b>One door in and one door out.</b> Unreal admits and retires layered moves in a
     * single place, {@code FlushMoveArrays} — "clears out any finished or invalid active moves and
     * adds any queued moves to the active moves" — and cancelling there only marks
     * ({@code CancelMovesByTag}: "schedule matching layered moves to be cancelled ASAP"). Ours had
     * two doors out, and only one of them did the work a move needs on its way through: the expiry
     * sweep collected the move's {@link FinishVelocity}, and {@code cancel} just removed it. So a
     * montage that was <b>cut</b> — which is every dodge ended in its own cancel window and every
     * attack cut by the next — left the body carrying the clip's last velocity and coasting on it,
     * a full block of backwards travel on a dodge whose tail steps back. Reported as "翻滚完会往回闪
     * 现一小段".
     *
     * <p>⚠️ The fix is not "make both doors remember": it is to have one. Everything that must
     * happen to a move as it ends happens in {@link #flush}, and nothing else may take a move out
     * of {@link #moves}.
     */
    private final List<LayeredMove> queued = new java.util.ArrayList<>(2);

    /**
     * Ends every move — through {@link #flush}, as every end is: the queued ones never started and
     * simply go, and the running ones are marked, so each leaves its {@link FinishVelocity} and is
     * told it ended. Emptying the lists here, a cut dash coasted on nothing and its end was never
     * heard.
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

    /** Ends every move of a kind. What a cancel is. */
    public boolean cancel(LayeredMoveType<?> type) {
        // ⚠️ A move that has not started yet simply goes: it produced nothing, so it has nothing to
        // leave behind, and running it through the flush would hand the body a finish velocity for
        // a move that never moved it. Unreal cancels queued moves the same way and says so where it
        // processes the requests — "Only removing active ones because queued ones were cancelled at
        // the time the request was added" (LayeredMove.cpp:394).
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
     * Ends every move carrying {@code tag} — Unreal's {@code CancelMovesByTag}
     * ({@code LayeredMove.cpp:138-148}): a queued one goes at once, a running one is marked and
     * ends at the next flush with its {@link FinishVelocity}, as {@link #cancel(LayeredMoveType)}.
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
     * Whether a <b>running</b> move carries {@code tag} — what a body holding it means. ⚠️ Not one
     * whose cancel is waiting for the flush, for {@link #moves}'s reason: it never generates again,
     * and whoever cancelled it must not be told it is still there.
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
     * Ends <b>one</b> move — the one handed in, if it is still running.
     *
     * <p>⚠️⚠️⚠️ The difference from {@link #cancel} is who gets to end whose travel, and it is not
     * academic. Something that queued a move and later wants it gone must say <i>which</i>: by the
     * time it asks, the move it queued may long since have been replaced by somebody else's, and
     * ending "every move of that kind" ends that somebody else's instead. Measured: a server's own
     * copy of a montage, finishing a few ticks after the owner's, cancelled the travel of the
     * <i>next</i> montage that the owner's request stream had already installed — so the body was
     * carried on one side and walked by the player's keys on the other.
     *
     * <p>Identity rather than a name or a type, because two montages can share both and the
     * question being asked is "is what I queued still the thing running".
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
     * <p>Finished moves are dropped <b>before</b> generating, so a move whose duration expired last
     * tick contributes nothing this one, and {@code elapsed} is advanced <b>after</b>, so a
     * zero-duration move gets exactly the one tick it asked for. Dropping is also where a finished
     * move's {@link FinishVelocity} is collected — see {@link #applyFinishVelocity}.
     *
     * <p>Combined by {@code mixer} — Unreal's {@code GenerateMixedMove}, which is handed the mover's
     * {@code UMovementMixer} for the same reason: how two moves combine is the mover's to decide,
     * not the group's.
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
            com.lowdragmc.entitystudio.core.movement.MovementMixer mixer,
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
            // ⭐⭐ The move's first tick, and the only moment it may read the world — see
            // LayeredMove.onStart.
            //
            // ⚠️ `elapsed` is the test rather than a separate "started" flag, and that is not
            // shorthand: elapsed is ALREADY replicated and rolled back. A replay resuming from a
            // snapshot taken mid-move arrives here with a non-zero elapsed and correctly does not
            // start it again; one resuming from before the move ran arrives at zero and correctly
            // does. A second flag saying the same thing is a second thing to keep in step, and
            // rollback is exactly where the two would drift apart.
            if (move.elapsed == 0f) {
                move.onStart(context);
            }
            scratch.reset();
            // the move's own mix mode, which it may change for this tick — Unreal initialises
            // MoveStep.MixMode the same way before GenerateMove
            scratch.mixMode = move.mixMode;
            // the move's first slice — MIN_VALUE is one whose first slice was handed back whole
            // (see handBack), which Unreal counts as still the first: no time had passed
            boolean first = move.elapsed <= Float.MIN_VALUE;
            boolean generated = move.generateMove(state, input, env, settings, scratch);
            move.elapsed += input.dt;
            if (!generated) {
                continue;
            }
            scratch.mixMode = mixedAs(move, scratch.mixMode, state, env);
            if (!first) {
                // ⚠️ A preferred mode is honoured on a move's FIRST slice only — Unreal wipes it
                // after (LayeredMoveBase.cpp:268-274, MovementModeStateMachine.cpp:321-324). A move
                // that asks every tick is a move that means "start me in this mode", and taking it
                // every tick pulled a body that had landed back into the air.
                scratch.requestedMode = null;
            }
            contributed = true;
            mixer.mixLayeredMove(move, scratch, out);
        }
        return contributed;
    }

    /**
     * The first <b>running</b> move that is a {@code kind}, subclasses included — Unreal's
     * {@code FLayeredMoveGroup::FindActiveMove}, which does not look in the queue.
     */
    @org.jetbrains.annotations.Nullable
    public <T extends LayeredMove> T findActive(Class<T> kind) {
        for (int i = 0; i < moves.size(); i++) {
            if (kind.isInstance(moves.get(i))) {
                return kind.cast(moves.get(i));
            }
        }
        return null;
    }

    /**
     * <b>Takes back the part of a slice the mode did not spend</b> — the solver's call, when a mode
     * hands the rest of the tick to another.
     *
     * <p>{@link #generate} advances every move by the whole slice, because a slice is all the time
     * that is left and nothing yet knows how much of it the mode will use. A mode that hands half of
     * it on is followed by a second slice of that half, which advances the moves again — so without
     * this, a tick where the mode changed aged every move by one and a half ticks, and the second
     * slice asked each move for a moment of its life it had not reached. Unreal cannot make the
     * mistake: a move's age there is the sub-step's start time minus its own, and the sub-step
     * starts {@code SubstepUsedMs} later ({@code MovementModeStateMachine.cpp:525}).
     *
     * <p>⚠️ Not below the smallest positive float. A move whose first slice was handed back whole
     * has run no time at all, but it has <i>started</i> — its {@code onStart} has sampled the world —
     * and {@code elapsed == 0} is what starting is judged by. Handing it back to zero would start it
     * a second time on the next slice, which for a move that commits to a facing is a second,
     * different commitment.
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
     * The frame handed to {@code onStart}/{@code onEnd}.
     *
     * <p>Rebuilt only when one of the three changes identity — once per mover in practice rather
     * than once per tick, for the reason the scratch buffers above exist.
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
    // Transient by construction: gathered while dropping finished moves at the top of `generate`
    // and consumed by `applyFinishVelocity` later in the same solver step. It never crosses a tick
    // boundary, which is why it is not part of the replicated state and why a rollback has nothing
    // to restore — see `copyFrom`.

    private boolean applyResidual;
    /** Whether the move that left the residual was one that kept the mode's vertical velocity. */
    private boolean residualKeepsVertical;

    private final org.joml.Vector3f residual = new org.joml.Vector3f();
    private float residualClamp = -1f;
    private boolean residualOverridden;
    private boolean clampOverridden;

    /**
     * ⭐⭐⭐ <b>The one place a layered move joins this group or leaves it</b> — Unreal's
     * {@code FlushMoveArrays}, "clears out any finished or invalid active moves and adds any queued
     * moves to the active moves".
     *
     * <p>Retire first, admit second, and the order is Unreal's: a move queued on the same tick that
     * another ended is a replacement, and admitting it before the old one had left would have the
     * two overlap for the slice they were never meant to share.
     *
     * <p>⚠️ Everything a move needs on its way out happens here and only here. It used to happen in
     * two places that had to agree — and they did not: {@code cancel} removed the move itself and
     * did not collect its {@link FinishVelocity}, so a <b>cut</b> montage left the body coasting on
     * the clip's last velocity. See {@link #queued}.
     */
    private void flush(
            MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, LayeredMove.Context context) {
        moves.removeIf(move -> {
            // ⚠️ With the frame, not without: a move whose ending is a rule rather than a duration
            // is being asked before anything has generated this tick, so its own cached view of the
            // world is last tick's. See LayeredMove.isFinished(state, input, env, settings).
            if (!move.cancelRequested && !move.isFinished(state, input, env, settings)) {
                return false;
            }
            // ⭐ Gather, then tell it. Unreal's order in the same place, for both the cancelled and
            // the finished sweep: GatherResidualVelocitySettings(Move, ...) and then
            // Move->EndMove(MoverComp, SimBlackboard, CurrentSimTimeMs) (LayeredMove.cpp:398-408,
            // 424-434). The hook is presentation and bookkeeping; what the simulation reads is the
            // FinishVelocity, which is why it is collected first and not from inside the hook.
            gatherFinishVelocity(move, state, env);
            move.onEnd(context);
            return true;
        });
        if (!queued.isEmpty()) {
            // ⚠️ onStart is NOT fired here, unlike Unreal's StartMove on this same path: ours keys
            // off `elapsed == 0` in the generate loop instead, because that marker is replicated
            // and rolled back and a hook fired here would not be. See the note there.
            moves.addAll(queued);
            queued.clear();
        }
    }

    /**
     * How a move is mixed in {@code state}: as authored, except Unreal's rule — root motion that
     * would override everything leaves the vertical to a body whose state says keep it; falling
     * does, so gravity goes on working ({@code MovementModeStateMachine.cpp:326-332}). Asked as a move
     * mixes and again as it ends, so the velocity it leaves behind keeps what it kept.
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
     * Collects one finished move's {@link FinishVelocity} — <b>Unreal's
     * {@code GatherResidualVelocitySettings}, transcribed</b>.
     *
     * <p>The combination rules mirror the mixing ones, and for the same reason: a move that
     * <i>overrode</i> the velocity while it ran gets to say what is left when it stops, and one that
     * merely added to it does not get to overrule that. Two overriding moves finishing on the same
     * tick is the one case with no good answer; Unreal logs and takes the last, so we do.
     */
    private void gatherFinishVelocity(LayeredMove move, MoveState state, MoveEnv env) {
        FinishVelocity finish = move.finish;
        MoveMixMode mix = mixedAs(move, move.mixMode, state, env);
        switch (finish.mode) {
            case MAINTAIN -> {
                // nothing: the velocity the move was producing is the answer, and the mode inherits it
            }
            case SET -> {
                // ⚠️ A move that left the vertical alone while it ran must leave it alone as it
                // ends, too. Otherwise a montage that finishes in mid-air zeroes the fall speed
                // the body had built up, and it starts falling again from nothing — the same
                // deletion the mix mode exists to prevent, one tick later. ⚠️ Unreal replaces the
                // whole velocity here (MovementModeStateMachine.cpp:385); this keeps our own rule.
                // ⚠️ Inside the branches, so the flag always describes the residual actually kept:
                // written before them, an additive move finishing on the same tick as an
                // overriding one left the override's velocity in place but took its flag away.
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
                    // "no way to really add clamping", as Unreal's own comment puts it, so the
                    // tighter of the two wins
                    residualClamp = residualClamp < 0f ? finish.clamp : Math.min(residualClamp, finish.clamp);
                }
            }
        }
    }

    /**
     * Applies what the moves that ended this tick asked to leave behind, and forgets it.
     *
     * <p><b>After the mode has had its say, and unconditionally.</b> Both halves matter. The tick a
     * move ends on is usually a tick where the group contributes nothing at all — the move was
     * dropped before generating — so gating this on "was there a layered contribution" would make
     * the feature fire only in the rare case where another move happened to still be running.
     * Unreal applies it in the same place, in {@code MovementModeStateMachine} just before the
     * combined move is executed.
     *
     * <p>{@code delta} is rewritten alongside the velocity for the reason {@code MovementMixer.mixProposedMoves}
     * gives: {@code simulate} sweeps the delta and then assigns the velocity to the state, so a body
     * that moved by one number and reported the other is a body whose animation and displacement
     * disagree.
     */
    public void applyFinishVelocity(ProposedMove out, float dt) {
        if (applyResidual || residualClamp >= 0f) {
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
     * Replaces the contents with an independent copy of {@code other}'s. See {@link LayeredMove#copy}.
     *
     * <p>The pending residual is cleared rather than copied, and that is not an oversight: it is
     * produced and consumed inside one {@code MoveSolver.step}, so at any moment a snapshot could be
     * taken there is none. Copying it would be copying a value that is always empty; leaving a stale
     * one behind would apply a dead move's parting velocity to a state that never ran it.
     */
    public void copyFrom(LayeredMoveGroup other) {
        moves.clear();
        queued.clear();
        // ⚠️ A move marked cancelled comes too, still marked: it has not left yet — it leaves
        // through the next flush, which is where it hands on its FinishVelocity. Dropped here, a
        // snapshot taken between a cancel and that flush lost the move, and a replay from it never
        // applied the finish velocity the original tick did. Unreal's group copies its pending
        // cancellations the same way (LayeredMove.cpp:233).
        for (int i = 0; i < other.moves.size(); i++) {
            LayeredMove move = other.moves.get(i);
            LayeredMove copy = move.copy();
            copy.cancelRequested = move.cancelRequested;
            moves.add(copy);
        }
        // ⚠️ And the queued ones: a move queued and not yet flushed is one this group is carrying,
        // and a snapshot that skipped it would lose every move made between a tick's solve and the
        // next one. Landing them as active is right too — the copy is the state as of a tick
        // boundary, which is the moment a flush would have admitted them.
        for (int i = 0; i < other.queued.size(); i++) {
            moves.add(other.queued.get(i).copy());
        }
        resetResidual();
    }

    /**
     * <b>By index — the wire form</b>, and by id on disk ({@link #writeIds}).
     *
     * <p>Both ends run the same build with the same mods, so the id ordering is agreed and sending
     * names would be paying to say what the receiver knows. A frame length per move so that a
     * receiver which lacks a kind can skip exactly that move rather than losing the rest of them.
     */
    public void write(ESStateOut out) {
        // ⚠️ The SET, queued included and cancelled excluded — see moves(). What goes on the wire
        // is what this group is carrying, not which side of a flush each move is on: a receiver
        // has no flush of its own to run and a move left out here is one it never hears about.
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
     * Where a save's moves are named rather than numbered: a count can never be negative, so the
     * two forms are told apart. ⚠️ A save from before a move carried its tags (R10) does not read —
     * every move's bytes now end with them — and it is not kept compatible.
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
            list.add(move);
        }
    }

    /**
     * The id form, for a save that may be opened by a build with a different set of mods.
     *
     * <p>⚠️ It existed from the start and no save ever used it — the state wrote the wire form to
     * disk too, so a mod added or removed between two sessions loaded a saved dash as another kind.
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

    /**
     * Said once per index, not once per packet: a mismatch repeats every correction, and a log line
     * twenty times a second is a log nobody reads.
     */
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
     * <p>⚠️ Into a buffer bound for wherever {@code out} is: a move writes its tags by this session's
     * table on the wire and by name on disk, and the flag that says which is on the buffer it is
     * handed. One shared wire buffer saved every move's tags as numbers the next load reads as
     * other tags.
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

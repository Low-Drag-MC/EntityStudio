package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.util.WarnOnce;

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

    public void clear() {
        moves.clear();
        queued.clear();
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
            return true;   // never started: nothing ran, so nothing is left behind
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
     * @return the mix mode of the combination, or null when nothing contributed
     */
    public MoveMixMode generate(MoveState state, MoveInput input, MoveEnv env,
                                SharedSettings settings, ProposedMove out) {
        LayeredMove.Context context = contextOf(state, env, settings);
        flush(state, input, env, settings, context);
        if (moves.isEmpty()) {
            return null;
        }
        // Unreal keeps these two on the mixer itself and clears them with ResetMixerState; ours are
        // per-round locals in all but name, cleared here for the same reason.
        highestPriority = Integer.MIN_VALUE;
        longestRunning = Float.NEGATIVE_INFINITY;
        MoveMixMode combined = null;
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
            boolean contributed = move.generateMove(state, input, env, settings, scratch);
            move.elapsed += input.dt;
            if (!contributed) {
                continue;
            }
            combined = mix(move, combined, out);
        }
        return combined;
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
     * <p><b>Override versus override is {@link LayeredMove#priority}</b>, and ties go to the move
     * that has been running longer — see {@link #winsOverride}.
     */
    private MoveMixMode mix(LayeredMove move, MoveMixMode combined, ProposedMove out) {
        MoveMixMode mode = move.mixMode;
        // ⚠️⚠️ Direction intent has its OWN rule, which is not the mix mode's — Unreal's
        // MixLayeredMove takes it whenever the move has some, the combination is not a full
        // override, and this move is at least as important as the best so far. So a move that
        // merely adds velocity can still say which way the body is trying to go, which is the
        // point of the quantity: it is about the character's decision, not about the arithmetic.
        if (move.priority >= highestPriority && combined != MoveMixMode.OVERRIDE_ALL
                && scratch.hasDirectionIntent) {
            out.directionIntent.set(scratch.directionIntent);
            out.hasDirectionIntent = true;
        }
        // ⚠️⚠️⚠️ ONLY the two full overrides block an additive layer, which is Unreal's gate
        // verbatim: `MixMode != OverrideVelocity && MixMode != OverrideAll`. Asking
        // `overridesVelocity()` instead swept in OVERRIDE_EXCEPT_VERTICAL_VELOCITY — and that is
        // the mix mode every MontageRootMotionMove uses, so a character playing an attack with
        // root motion silently absorbed every knockback, wind volume and conveyor pushing it.
        // Nothing threw; the push just did not happen.
        boolean alreadyOverridden = combined == MoveMixMode.OVERRIDE_VELOCITY
                || combined == MoveMixMode.OVERRIDE_ALL;
        if (mode == MoveMixMode.ADDITIVE_VELOCITY) {
            if (alreadyOverridden) {
                return combined;   // skipped, not layered on top — see the note above
            }
            // `out` was reset before the first contribution, so adding is right for that one too
            out.velocity.add(scratch.velocity);
            if (scratch.hasAngularVelocity) {
                out.angularYaw += scratch.angularYaw;
                out.angularPitch += scratch.angularPitch;
                out.angularRoll += scratch.angularRoll;
                out.hasAngularVelocity = true;
                // ⚠️ Carried, because it decides what the SECOND mixing step does with the result
                // (SharedSettings.allowTurnDuringRootMotion). Dropping it here leaves a flag that
                // works in a unit test of the solver and never once fires in a world.
                out.angularIsRootMotion |= scratch.angularIsRootMotion;
            }
            if (scratch.requestedMode != null) {
                out.requestMode(scratch.requestedMode, scratch.remainingDt);
            }
            return combined == null ? mode : combined;
        }

        if (!winsOverride(move)) {
            return combined;
        }
        out.velocity.set(scratch.velocity);
        // ⚠️⚠️⚠️ EVERY override takes the angular velocity, not only OVERRIDE_ALL. Unreal's
        // EMoveMixMode::OverrideVelocity is documented as "Velocity (linear AND angular) should
        // override others" and all four of its mixing branches assign it.
        //
        // Gated on OVERRIDE_ALL, an author who picked "Override Velocity" on a movement graph and
        // wired up Angular Yaw had the turn silently dropped and watched the mode turn the body
        // its own way instead. It survived because the only override-mixing move that existed,
        // MontageRootMotionMove, is deliberately built to produce no angular velocity — so the
        // one consumer could not see the hole. MoveGraphResult can.
        // ⚠️ Only a move that HAS a turn overrides one — see ProposedMove.hasAngularVelocity. A
        // root motion move produces none, and taking its zero was "hold right, roll, snap back".
        if (scratch.hasAngularVelocity) {
            out.angularYaw = scratch.angularYaw;
            out.angularPitch = scratch.angularPitch;
            out.angularRoll = scratch.angularRoll;
            out.hasAngularVelocity = true;
            // ⚠️ Assigned, not or-ed: the turn that survives is this move's, so where it came from
            // is this move's answer too. An override by a graph-authored move after a montage's
            // must not inherit "this came out of a clip" and become composable behind its author.
            out.angularIsRootMotion = scratch.angularIsRootMotion;
        }
        if (scratch.requestedMode != null) {
            out.requestMode(scratch.requestedMode, scratch.remainingDt);
        }
        return mode;
    }

    /**
     * Whether this overriding move beats the overriding move that has won the round so far.
     *
     * <p>{@code UMovementMixer::CheckPriority}, term for term: a strictly higher priority takes it
     * outright, and an equal priority takes it only by having started earlier.
     *
     * <p>⚠️ <b>Unreal compares an absolute {@code StartSimTimeMs}; we compare {@link
     * LayeredMove#elapsed}, which is the same order read backwards</b> — every active move is ticked
     * by this same group every tick, so "has been running longer" and "started earlier" cannot
     * disagree. Doing it that way is not a shortcut: the solver is a pure function with no clock in
     * it, so an absolute start time would have to be a second replicated field carrying information
     * {@code elapsed} already carries.
     *
     * <p>The result is <b>independent of the order the moves were queued in</b>, which is the
     * property worth having and the reason both branches update the running answer rather than
     * short-circuiting on the first override seen.
     */
    /**
     * The frame handed to {@code onStart}/{@code onEnd}.
     *
     * <p>Rebuilt only when one of the three changes identity — once per mover in practice rather
     * than once per tick, for the reason the scratch buffers above exist.
     */
    private LayeredMove.Context contextOf(MoveState state, MoveEnv env, SharedSettings settings) {
        if (context == null || contextState != state || contextEnv != env
                || contextSettings != settings) {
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

    private boolean winsOverride(LayeredMove move) {
        if (move.priority > highestPriority) {
            highestPriority = move.priority;
            longestRunning = move.elapsed;
            return true;
        }
        if (move.priority == highestPriority && move.elapsed > longestRunning) {
            longestRunning = move.elapsed;
            return true;
        }
        return false;
    }

    // ---- mixing scratch for one round. Not state: cleared at the top of every generate ----

    private int highestPriority;
    private float longestRunning;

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
     * Collects one finished move's {@link FinishVelocity} — <b>Unreal's
     * {@code GatherResidualVelocitySettings}, transcribed</b>.
     *
     * <p>The combination rules mirror the mixing ones, and for the same reason: a move that
     * <i>overrode</i> the velocity while it ran gets to say what is left when it stops, and one that
     * merely added to it does not get to overrule that. Two overriding moves finishing on the same
     * tick is the one case with no good answer; Unreal logs and takes the last, so we do.
     */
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
    private void flush(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings,
                       LayeredMove.Context context) {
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
            gatherFinishVelocity(move);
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

    private void gatherFinishVelocity(LayeredMove move) {
        FinishVelocity finish = move.finish;
        switch (finish.mode) {
            case MAINTAIN -> {
                // nothing: the velocity the move was producing is the answer, and the mode inherits it
            }
            case SET -> {
                // ⚠️ A move that left the vertical alone while it ran must leave it alone as it
                // ends, too. Otherwise a montage that finishes in mid-air zeroes the fall speed
                // the body had built up, and it starts falling again from nothing — the same
                // deletion the mix mode exists to prevent, one tick later.
                // ⚠️ Inside the branches, so the flag always describes the residual actually kept:
                // written before them, an additive move finishing on the same tick as an
                // overriding one left the override's velocity in place but took its flag away.
                if (move.mixMode.overridesVelocity()) {
                    residual.set(finish.velocity);
                    residualOverridden = true;
                    residualKeepsVertical = move.mixMode.keepsVerticalVelocity();
                } else if (!residualOverridden) {
                    residual.add(finish.velocity);
                    residualKeepsVertical = move.mixMode.keepsVerticalVelocity();
                }
                applyResidual = true;
            }
            case CLAMP -> {
                if (move.mixMode.overridesVelocity()) {
                    residualClamp = finish.clamp;
                    clampOverridden = true;
                } else if (!clampOverridden) {
                    // "no way to really add clamping", as Unreal's own comment puts it, so the
                    // tighter of the two wins
                    residualClamp = residualClamp < 0f ? finish.clamp
                            : Math.min(residualClamp, finish.clamp);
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
     * <p>{@code delta} is rewritten alongside the velocity for the reason {@code MoveSolver.merge}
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
        // ⚠️ From the SET, not from the running list: a move queued and not yet flushed is one this
        // group is carrying, and a snapshot that skipped it would lose every move made between a
        // tick's solve and the next one. Landing them all as active is right too — the copy is the
        // state as of a tick boundary, which is the moment a flush would have admitted them.
        List<LayeredMove> all = other.moves();
        for (int i = 0; i < all.size(); i++) {
            moves.add(all.get(i).copy());
        }
        resetResidual();
    }

    /**
     * <b>By index — the wire form.</b>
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
        out.varInt(all.size());
        for (int i = 0; i < all.size(); i++) {
            LayeredMove move = all.get(i);
            out.varInt(move.type().index());
            writePayload(move, out);
        }
    }

    public void read(ESStateIn in) {
        List<LayeredMove> list = moves;
        moves.clear();
        queued.clear();
        int count = in.varInt();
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

    /** The id form, for a save that may be opened by a build with a different set of mods. */
    public void writeIds(ESStateOut out) {
        List<LayeredMove> all = moves();
        out.varInt(all.size());
        for (int i = 0; i < all.size(); i++) {
            LayeredMove move = all.get(i);
            out.utf(move.type().id());
            writePayload(move, out);
        }
    }

    public void readIds(ESStateIn in) {
        List<LayeredMove> list = moves;
        moves.clear();
        queued.clear();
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
        WarnOnce.warn("layered-move-index:" + index,
                "a layered move of wire index {} was dropped: this side has {} kind(s) registered. "
                        + "Either LayeredMoves.bootstrap() did not run, or a kind was added without "
                        + "being listed there.", index, LayeredMoves.sorted().size());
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

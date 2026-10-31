package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator;
import com.lowdragmc.entitystudio.core.movement.turn.TurnOverrideIntentBlock;
import org.joml.Vector3f;

/**
 * One tick of movement: decide, execute, and switch modes if the mode says so.
 *
 * <p><b>{@link #step} is a pure function of its arguments.</b> No clock, no world, no RNG, no static
 * mutable state — the only way out is the {@link MoveExecutor}, and the only way in is
 * {@link MoveEnv}. That is not an aesthetic preference: client prediction is "restore an old state
 * and replay the inputs since", and every one of those exclusions is a way a replay could produce a
 * different answer than the original run. Getting this right now is what keeps prediction an
 * addition later rather than a rewrite.
 *
 * <p><b>It knows nothing about legs, floors or jumping.</b> Those are facts about particular kinds
 * of mover, and they live in the modes that have them and in the {@link MoveStateBlock}s those
 * modes declare — a flying sword runs through this same function and pays for none of it.
 *
 * <p>The mode loop is Unreal's sub-step loop ({@code MovementModeStateMachine.cpp:241-530}): a mode
 * that decides mid-tick it is the wrong mode hands the time it did not spend to its successor, and a
 * transition takes a slice before its mode has spent any of it. The shipped modes spend their whole
 * slice — vanilla's collision leaves none of it unspent — so what they hand on is nothing.
 */
public final class MoveSolver {

    /**
     * Cap on mode changes within one tick.
     *
     * <p>Two modes can each conclude the other should be running — walking finds no floor and asks
     * for falling, falling finds a floor and asks for walking, on a surface that is marginal for
     * both. Without a cap that is an infinite loop inside a tick, which presents as the server
     * hanging rather than as anything about movement. Unreal guards the same loop differently: it
     * counts sub-steps that handed their whole slice back, ten in a row by default
     * ({@code MaxTimesToRefundSubstep}, {@code MoverDeveloperSettings.cpp:8}), and then spends the
     * slice anyway. This counts the changes a tick may make, which catches the same spin.
     */
    public static final int MAX_MODE_CHANGES = 8;

    /** What "nothing is steering this body" writes into the state's intent. */
    private static final org.joml.Vector3f ZERO_INTENT = new org.joml.Vector3f();
    /** A body's up, in its own frame — see where the solver turns into it. */
    private static final org.joml.Vector3fc LOCAL_UP = new org.joml.Vector3f(0f, 1f, 0f);

    /**
     * Turns what a mode works with — the state's velocity, the stick, the proposal — into the body's
     * frame or back out (doc 43). Nothing when the body's up is the world's.
     */
    private static void intoFrame(MoveState state, Scratch scratch, org.joml.Vector3fc up,
                                  boolean turned, boolean toLocal) {
        if (!turned) {
            return;
        }
        if (toLocal) {
            MovementUtils.worldToLocal(up, state.velocity);
            MovementUtils.worldToLocal(up, scratch.slice.intent);
        } else {
            MovementUtils.localToWorld(up, state.velocity);
            MovementUtils.localToWorld(up, scratch.slice.intent);
        }
        scratch.proposed.intoFrame(up, toLocal);
    }

    private MoveSolver() {
    }

    /**
     * Advances {@code state} by one input.
     *
     * @param scratch reusable buffers, so a thousand movers do not allocate a thousand times
     */
    public static void step(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings,
                            ModeTable modes, MoveExecutor executor, Scratch scratch) {
        // ⭐ Which way is up, and what pulls, before anything asks — Unreal's GetUpDirection and
        // GetGravityAcceleration, from what the state overrides and what the world pulls with. After
        // the instant effects, which run before the step and may have just changed the override.
        env.resolveGravity(state.gravity);
        // what a tag the state names means is this table's modes
        env.tags.bind(modes);
        // Resolved once rather than per slice: a lookup is an array read, but the two null checks
        // that follow it are a rule, and a rule asked in four places is a rule that can disagree
        // with itself.
        //
        // ⚠️ Null is not a fault — it is what a mover whose modes declared no shared numbers looks
        // like, which is Unreal's FindSharedSettings returning nullptr. What it means here is that
        // the solver has no opinion about turning or about planes, and the modes get on with it.
        CharacterMovementSettings character = settings.characterMovement();
        PlanarConstraintSettings plane = settings.get(PlanarConstraintSettings.TYPE);
        boolean constrained = plane != null && plane.constrainToPlane;

        float remaining = input.dt;
        int changes = 0;
        /** Which pass of the loop this is — Unreal's SubStepCount, which bFirstSubStepOnly reads. */
        int slice = 0;
        // what counts ticks counts this one, once, however many slices it is cut into
        state.beginTick(input, env);
        // Every sweep below goes through this, so the state's location stays true across a sliced
        // tick — which the plane constraint reads. See LocationTracker.
        MoveExecutor tracked = scratch.tracker.begin(executor, state);

        // ⭐ The platform's turn, before anything else looks at the facing. A body carried by a
        // rotating base is turned by it — Unreal does this to the component's quaternion in
        // ApplyMovementBaseChange (BasedMovementUtils.cpp:331-349).
        //
        // ⚠️ The facing only. Unreal keeps the world velocity while it carries a body ("keep same
        // velocity", :519-524), and so does this now; turning it too was ours. A rider walking across
        // a turning deck is walked by its own input, which already points where it means to go.
        //
        // ⚠️ Before the loop and once, not per slice: the whole tick's turn happened once, whatever
        // the tick is divided into.
        //
        // ⚠️ It is applied to the body's facing rather than proposed as an angular velocity,
        // because it is not something the body did: a turn generator that finds itself pointing
        // somewhere new will turn back toward its target from there, which is exactly right, and
        // a body that was asked for no facing keeps the platform's rotation — its current facing
        // is its target — which is also exactly right.
        if (env.baseCarryYaw != 0f) {
            state.yaw = MovementUtils.wrapDegrees(state.yaw + env.baseCarryYaw);
        }

        // ⭐ Carried by whatever the body is standing on, in a sweep of its own before the modes run —
        // Unreal's ApplyMovementBaseChange, which moves a based body out of band from the
        // simulation and sweeps "in case the base movement pushes us into an obstacle... we need to
        // get scraped off" (BasedMovementUtils.cpp:354-360).
        //
        // ⚠️⚠️ A sweep of its own, and not folded into the mode's step as it was: what a mode sweeps
        // it reads back as its own movement. A rider walking against a platform's travel that
        // brushed a wall took the combined displacement for its walk and turned its velocity round
        // to match — the platform's speed, the wrong way.
        //
        // ⚠️ Along the plane, for a constrained body: the constraint is absolute, and a plane a
        // platform can carry you off is not one.
        //
        // ⚠️ Through the base (MOVECOMP_IgnoreBases): it moved first, so a deck rising under its rider
        // would otherwise stop the very carry that is following it.
        if (env.baseCarry.lengthSquared() > 0f) {
            scratch.carry.set(env.baseCarry);
            if (constrained) {
                MovementUtils.projectOntoPlane(scratch.carry, plane.planeConstraintNormal);
            }
            scratch.sweep.reset();
            tracked.sweepCarry(scratch.carry, env.up, state.liveMovementBase(), scratch.sweep);
        }

        while (remaining > 1e-6f && changes < MAX_MODE_CHANGES) {
            scratch.slice.copyFrom(input);
            scratch.slice.dt = remaining;

            // What was asked for, folded into the state, before anything reads it. Stance —
            // crouching, sprinting — is a fact about the body that follows from the request and that
            // three different things need: the mode that scales speed by it, the watcher across the
            // map that animates it, and the replay that reproduces it. Doing it here rather than in
            // each mode is the same call as the default angular velocity below, for the same reason.
            state.observeInput(scratch.slice, env);
            // Unreal's OnPreMovement, at the top of every sub-step — after the stance above, so a
            // modifier may overrule it for the slice it is about to run in
            MovementModifier.Context hooks = scratch.hooksFor(state);
            state.modifiers.preMovement(hooks, scratch.slice);

            // The running mode's own rules, then the ones that hold whatever runs, evaluated before
            // the mode gets the slice. Deliberately first: "you are in deep water" has to beat
            // whatever walking was about to do, and a rule that only got a say after the mode had
            // already moved the entity would spend a tick doing the wrong physics before correcting.
            // (Before the mode GENERATES, too, where Unreal asks after — see MoveTransition for why.)
            boolean firstSlice = slice == 0;
            String forced = transitionTo(state, scratch.slice, env, settings, modes, slice);
            slice++;
            if (forced != null) {
                changes++;
                if (forced.equals(state.modeId)) {
                    // a rule that allows re-entry, naming the mode that runs: out and back in, so
                    // the mode is told to start over — see MoveTransition.allowModeReentry. A rule
                    // re-entered it, so it is the rules' now
                    state.modeRequested = false;
                    enterModeAfterWrite(state, modes, state.modeId, true, env, input.tick);
                } else {
                    switchMode(state, modes, forced, env, input.tick, false);
                }
                // Unreal ends every sub-step with OnPostMovement, one a transition took included
                state.modifiers.postMovement(hooks, scratch.slice);
                continue;   // no time consumed: the new mode gets the whole remaining slice
            }

            MovementMode mode = modes.get(state.modeId);
            if (mode == null) {
                // an id nothing registered: stay put rather than throw. A prefab referring to a mode
                // this installation does not have should be inert, not fatal to the entity's tick.
                state.modifiers.postMovement(hooks, scratch.slice);
                return;
            }

            // ⭐⭐⭐ INTO THE BODY'S FRAME (doc 43), from here until the mode has simulated: the
            // velocity and the stick turned so that the body's up is +y. Every move and every mode
            // then does its arithmetic as it always has — y is vertical, x and z are the ground —
            // whichever way the body stands, and what is proposed is swept through an executor that
            // turns it back into the world. Unreal writes each mode against its UpDirection instead
            // (projections everywhere); turning the frame once gets the same answer from the modes
            // as they are, and from a third party's that never heard of gravity turning. With the
            // world's up nothing turns, to the bit.
            org.joml.Vector3fc up = env.up;
            boolean turned = !MovementUtils.isWorldUp(up);
            if (turned) {
                MovementUtils.worldToLocal(up, state.velocity);
                MovementUtils.worldToLocal(up, scratch.slice.intent);
            }

            // Layered moves first, the mode second, then mixed — Unreal's order in
            // MovementModeStateMachine, and it has to be this way round: a move that overrides
            // everything must be able to stop the mode being asked at all, and a move that prefers a
            // mode has to be able to put the body in it before that mode is asked. Both mixing steps
            // are the mover's MovementMixer's, as Unreal's are.
            MovementMixer mixer = scratch.mixer;
            scratch.layered.reset();
            boolean layered = state.layered.generate(state, scratch.slice, env, settings, mixer,
                    scratch.layered);

            // ⭐⭐ A layered move's PREFERRED MODE, taken up now — before the mode is asked, so the
            // mode that generates this slice is the one the move wanted. Unreal's SetModeImmediately
            // (MovementModeStateMachine.cpp:351-355), and like it:
            //   - only on the move's first slice — the group clears it after that
            //     (LayeredMoveBase.cpp:268-274), so a jump that lands can walk;
            //   - not when an instant effect already put the body in a mode this slice — that is
            //     the more specific instruction.
            String preferred = layered ? scratch.layered.requestedMode : null;
            if (preferred != null && !(firstSlice && scratch.modeSetByInstantEffect)
                    && modes.has(preferred) && !preferred.equals(state.modeId)) {
                changes++;
                switchMode(state, modes, preferred, env, input.tick, true);
                mode = modes.get(state.modeId);
            }

            scratch.proposed.reset();

            // Filled in before the mode is asked, so a mode that has no opinion about facing still
            // turns, and one that does simply overwrites it. Mover layers it the same way — a shared
            // helper computes a turn and the mode's own TurnGenerator replaces it — and the
            // alternative, asking every mode to remember, is a rule that the fourth mode somebody
            // writes silently does not follow.
            //
            // ⭐⭐⭐ The mode's own generator wins when it has one, which is Unreal's shape exactly:
            // ComputeControlledGroundMove fills in a turn from the shared helper, and then
            // `if (TurnGenerator) { AngularVelocity = Execute_GetTurn(...) }` replaces it
            // (WalkingMode.cpp:116-119). Absent means "use the default", which is why the slot is
            // nullable rather than pre-filled with a linear one.
            //
            // ⚠️⚠️ The generator is asked whenever there is one — Unreal has no gate in front of it.
            // There was one here (`turnBody`) because a LeashedTurnGenerator handed its own facing as
            // the target still drags the body to the edge of the leash, so "do not turn" needed more
            // than a zero intent. That is the leash doing what it is for: vanilla drags a standing
            // body after its head too. A body that must not turn at all has no generator that turns
            // it, and asks for no facing.
            Vector3f target = MovementUtils.intendedOrientation(state, scratch.slice, settings,
                    env.up, scratch.target);
            TurnGenerator turning = mode.turnGenerator();
            // ⭐ A Turn Window's rate, when one was open as the request was made (TurnOverride): the facing it wrote
            // into the request, at its own rate, in place of the mode's rate AND its generator — a leash would pin
            // "the camera steers the laser" to the edge of itself.
            TurnOverrideIntentBlock override = scratch.slice.peekIntentBlock(TurnOverrideIntentBlock.TYPE);
            if (override != null) {
                Vector3f turn = MovementUtils.angularVelocityToward(state, target, override.rate,
                        scratch.slice.dt, scratch.turn);
                scratch.proposed.angularPitch = turn.x;
                scratch.proposed.angularYaw = turn.y;
                scratch.proposed.angularRoll = turn.z;
            } else if (turning == null) {
                if (character != null) {
                    Vector3f turn = MovementUtils.angularVelocityToward(state, target,
                            character.turningRate, scratch.slice.dt, scratch.turn);
                    scratch.proposed.angularPitch = turn.x;
                    scratch.proposed.angularYaw = turn.y;
                    scratch.proposed.angularRoll = turn.z;
                }
            } else {
                Vector3f turn = turning.getTurn(target.y, target.x, target.z, state,
                        scratch.slice, env, settings, scratch.slice.dt, scratch.proposed,
                        scratch.turn);
                scratch.proposed.angularPitch = turn.x;
                scratch.proposed.angularYaw = turn.y;
                scratch.proposed.angularRoll = turn.z;
            }

            if (!layered || !scratch.layered.mixMode.overridesEverything()) {
                mode.generateMove(state, scratch.slice, env, settings, scratch.proposed);
            }
            if (layered) {
                if (override != null && scratch.layered.angularIsRootMotion) {
                    // the Turn Window's say over the play's: whether the turn above goes on under the clip
                    scratch.layered.rootMotionTurn = override.rootMotionTurn;
                }
                // the body's up, in the body's frame
                mixer.mixProposedMoves(scratch.layered, LOCAL_UP, scratch.slice.dt, settings,
                        scratch.proposed);
            }
            // And what a move that ENDED this tick asked to leave behind — after the mixing, and
            // ⚠️ unconditionally, because the tick a move ends on is a tick where the group usually
            // contributed nothing: the move was dropped before generating. Gating this on a
            // contribution would make finish velocity fire only in the rare case where some other
            // move happened to still be running. Unreal applies it in the same place,
            // MovementModeStateMachine, just before executing the combined move.
            state.layered.applyFinishVelocity(scratch.proposed, scratch.slice.dt);

            // ⭐ Unreal's ProcessGeneratedMovement: the last word on the proposal before it is
            // executed, after the modes and the layered moves have both had theirs.
            if (scratch.processGeneratedMovement != null) {
                // handed the world, as Unreal hands it: out of the body's frame and back
                intoFrame(state, scratch, up, turned, false);
                scratch.processGeneratedMovement.process(state, scratch.slice, scratch.proposed);
                intoFrame(state, scratch, up, turned, true);
            }

            // ⭐ The plane, on what is about to be executed — Unreal's ConstrainDirectionToPlane
            // and SnapUpdatedComponentToPlane, both of them, here.
            //
            // ⚠️ AFTER everything that proposes motion, so a layered move, a mode and a finish
            // velocity are all constrained alike; a constraint applied before the merge would be
            // one any override could step straight out of.
            if (constrained) {
                // the plane is the world's, and so is where the body is
                scratch.proposed.intoFrame(up, false);
                constrainToPlane(state, scratch.proposed, plane);
                scratch.proposed.intoFrame(up, true);
            }

            mode.simulate(state, scratch.slice, env, settings, scratch.proposed,
                    turned ? scratch.frame.wrap(tracked, up) : tracked, scratch.sweep);
            // still in the body's frame, as the stick and the sweep both are
            state.observeMove(scratch.slice, scratch.sweep);

            // ⭐⭐⭐ OUT OF THE BODY'S FRAME: the velocity back into the world, and the proposal with
            // it, for what reads it below
            intoFrame(state, scratch, up, turned, false);

            // ⭐ What the body decided it was trying to do, kept so it replicates — see
            // MoveState.moveDirectionIntent. Written after simulate, so a mode that revised its
            // own intent while moving is the one that is recorded.
            state.moveDirectionIntent.set(scratch.proposed.hasDirectionIntent
                    ? scratch.proposed.directionIntent : ZERO_INTENT);

            String next = scratch.proposed.requestedMode;
            boolean staying = next == null || next.equals(state.modeId) || !modes.has(next);

            // what the mode hands on, held to the slice it had — Unreal's clamp
            // (MovementModeStateMachine.cpp:452, 511), compared in FMath::Clamp's order so that a
            // NaN hands the whole slice on, as it does there. A mode that handed on more than it was
            // given ran the tick long, and one that handed on NaN turned the body by NaN
            float handedOn = scratch.proposed.remainingDt < remaining
                    ? scratch.proposed.remainingDt : remaining;
            handedOn = handedOn > 0f ? handedOn : 0f;
            // for the part of the tick this mode actually simulated, and no more: a mode that hands
            // half the tick to its successor has turned the body for half a tick
            float consumed = staying ? remaining : remaining - handedOn;
            state.yaw = MovementUtils.wrapDegrees(state.yaw + scratch.proposed.angularYaw * consumed);
            state.pitch = MovementUtils.wrapDegrees(
                    state.pitch + scratch.proposed.angularPitch * consumed);
            state.roll = MovementUtils.wrapDegrees(
                    state.roll + scratch.proposed.angularRoll * consumed);
            // ⭐ And the rate it turned at, kept so it replicates — see
            // MoveState.angularVelocityDegrees. The proposal's, not (new − old) / dt: those differ
            // on a sliced tick, and the proposal is the number the body was actually turned by.
            state.angularVelocityDegrees.set(scratch.proposed.angularPitch,
                    scratch.proposed.angularYaw, scratch.proposed.angularRoll);

            // ⚠️⚠️⚠️ A second clamp used to sit here — the body/look leash, applied to the RESULT of
            // the turn rather than to its target, on the argument that a player spinning the camera
            // can leave the window faster than any rate could bring them back. It is gone with the
            // leash itself (LeashedTurnGenerator says why), and its absence is the whole
            // behavioural difference: the facing is now exactly what the turn generator produced,
            // and nothing reaches in afterwards to move it. Unreal has no such step — a turn there
            // is the angular velocity and nothing else.
            //
            // ⭐ The rule itself is not gone, it moved to where it can be chosen: LeashedTurnGenerator
            // is the same clamp, applied by a generator that can see both angles, on the one mode an
            // author picked it for — instead of a dial every prefab in the world carried.

            if (staying) {
                // Unreal's OnPostMovement ends the sub-step
                state.modifiers.postMovement(hooks, scratch.slice);
                return;   // the mode consumed the whole slice, or asked for one this mover lacks
            }
            // the moves were aged by the whole slice before anyone knew the mode would hand some of
            // it on; the next slice ages them by that part again
            state.layered.handBack(remaining - consumed);
            remaining = handedOn;
            changes++;
            switchMode(state, modes, next, env, input.tick, false);
            // ⚠️ and after the change, as Unreal orders it (AdvanceToNextMode, then OnPostMovement:
            // MovementModeStateMachine.cpp:516-523) — the same side of it a transition's slice is on
            state.modifiers.postMovement(hooks, scratch.slice);
            if (consumed <= 0f && remaining >= input.dt) {
                // a mode that switched without consuming any time — allowed once, but if the next
                // one does the same we would spin. The change counter is what stops it.
                remaining = Math.max(0f, remaining - 1e-6f);
            }
        }
    }

    /**
     * <b>Holds a constrained body on its plane</b> — both halves of it, in one place.
     *
     * <h2>⭐ Why this is one function now and was two files</h2>
     *
     * <p>Taking the off-plane component out of the proposed movement is only half a constraint: it
     * stops a body leaving the plane and does nothing about a body that is already off it. And
     * something always is, because <b>the solver is not the only thing that moves the body</b> —
     * vanilla's collision slides it along a wall, a boat or another entity shoves it, a piston
     * pushes it, an instant effect teleports it, and none of that goes through a proposal.
     *
     * <p>The pull-back needs a position, {@link MoveState} deliberately did not have one, and so the
     * second half lived in a {@code MoveExecutor} wrapper in the runtime that read the entity
     * directly — which meant the rule existed in two files, applied at two different moments, and
     * could only ever be half-tested by anything without a world. Giving the state a location
     * retired the wrapper entirely.
     *
     * <h2>⭐ Folded into the step, not applied as a snap</h2>
     *
     * <p>The correction is added to the displacement about to be swept, so it goes through vanilla's
     * collision like everything else: a body a long way off its plane is pulled back as far as the
     * world allows and is stopped by whatever is between — rather than being teleported into a
     * wall, which is what writing the position directly would do.
     *
     * <p>⚠️ The <b>velocity</b> as well as the step. The velocity becomes {@code state.velocity}, so
     * leaving its off-plane component in would have a body accumulate speed it is never allowed to
     * use — and spend all of it the instant the constraint was lifted.
     */
    private static void constrainToPlane(MoveState state, ProposedMove proposed,
                                         PlanarConstraintSettings plane) {
        Vector3f normal = plane.planeConstraintNormal;
        MovementUtils.projectOntoPlane(proposed.velocity, normal);
        MovementUtils.projectOntoPlane(proposed.delta, normal);
        float off = MovementUtils.offPlane(state.locationX(), state.locationY(), state.locationZ(),
                normal, plane.planeConstraintOffset);
        if (off != 0f) {
            proposed.delta.x -= normal.x * off;
            proposed.delta.y -= normal.y * off;
            proposed.delta.z -= normal.z * off;
        }
    }

    /**
     * The first rule that wants a different mode, or null — the running mode's own rules, then the
     * table's.
     *
     * <p>Priority is the order of those two lists, not a veto: a rule naming the running mode is
     * no match (see {@link #firstMatch}), so "flight holds" does not silence anything below it.
     * What outranks what is decided by placing a rule first on the modes it should outrank — see
     * {@link MovementModes#character}.
     *
     * <p>A rule naming a mode this mover does not have is <b>skipped rather than obeyed or
     * fatal</b>: one rule is meant to be shared by movers with different tables, so a landlocked
     * mover carrying "deep water means swim" must fall through to whatever else it does know how to
     * do, not be silenced by a rule it cannot act on.
     *
     * <p>Both skips are also what stop the loop above spinning: without them a rule that keeps
     * saying "swim" while swimming would burn the change budget every tick.
     */
    private static String transitionTo(MoveState state, MoveInput input, MoveEnv env,
                                       SharedSettings settings, ModeTable modes, int slice) {
        // the running mode's own rules first, then the ones that hold whatever runs — Unreal's
        // order, MovementModeStateMachine.cpp:405-440
        String next = firstMatch(modes.transitionsOf(state.modeId), state.modeId, state, input,
                env, settings, modes, slice, true);
        return next != null ? next : firstMatch(modes.transitions(), state.modeId, state, input,
                env, settings, modes, slice, true);
    }

    /**
     * <b>Whether putting the body in {@code modeId} would be undone before it moves</b> — its rules,
     * then the table's, asked as the first slice would ask them, and nothing triggered.
     *
     * <p>The question a request's suggested mode is put to before it is taken. A client fills that
     * in and the server simulates from it, so without the question a client names its mode — and one
     * the rules would send straight back still runs its {@code onEnter}, which a refused suggestion
     * has no business doing (flight's clears {@code grounded}, and a jump taken on the same tick then
     * loses its take-off). ⚠️ Stricter than Unreal, which queues the suggestion unchecked.
     *
     * <p>⚠️⚠️ Asked as a body that entered by <b>suggestion</b> would be — not requested — whatever
     * brought it into the mode it is in now. {@link MoveState#modeRequested} describes the running
     * mode; left as it is, a body the game had put somewhere by request would carry that into the
     * question, and flight's rule would let a client's "flying" through.
     */
    public static boolean wouldLeave(String modeId, MoveState state, MoveInput input, MoveEnv env,
                                     SharedSettings settings, ModeTable modes) {
        boolean requested = state.modeRequested;
        state.modeRequested = false;
        try {
            return firstMatch(modes.transitionsOf(modeId), modeId, state, input, env, settings, modes,
                    0, false) != null
                    || firstMatch(modes.transitions(), modeId, state, input, env, settings, modes, 0,
                    false) != null;
        } finally {
            state.modeRequested = requested;
        }
    }

    /**
     * The first rule in {@code rules} that names a mode to go to from {@code running} — triggered
     * when {@code trigger} says so — or null.
     *
     * <p>⚠️⚠️ A rule naming the <b>running</b> mode is not a match unless it allows re-entry, and
     * the rules after it are still asked (Unreal: {@code if (NextMode != CurrentModeName ||
     * bAllowModeReentry)}, else carry on). It used to end the search — "already there, and nothing
     * below may talk us out of it" — which made a rule that merely agreed with the current mode a
     * veto over every rule after it. That was ours.
     */
    private static String firstMatch(java.util.List<MoveTransition> rules, String running,
                                     MoveState state, MoveInput input, MoveEnv env,
                                     SharedSettings settings, ModeTable modes, int slice,
                                     boolean trigger) {
        for (int i = 0; i < rules.size(); i++) {   // indexed: no iterator, twenty times a second
            MoveTransition rule = rules.get(i);
            if (slice > 0 && rule.firstSubStepOnly) {
                continue;
            }
            String next = rule.evaluate(state, input, env, settings);
            if (next == null || !modes.has(next)) {
                continue;
            }
            if (next.equals(running) && !rule.allowModeReentry) {
                continue;
            }
            if (trigger) {
                rule.onTrigger(state, running, next);
            }
            return next;
        }
        return null;
    }

    /**
     * <b>Enters a mode properly</b> — with the {@code onExit}/{@code onEnter} the modes are
     * entitled to.
     *
     * <p>⚠️⚠️⚠️ For callers that changed {@link MoveState#modeId} by writing it, which an instant
     * effect does ({@code ApplyVelocityEffect.forceMode}, {@code JumpImpulseEffect}). Writing the
     * field alone <b>skips both hooks</b>: the mode being left never tidies up and the mode being
     * entered never initialises, so a body launched out of walking keeps whatever the walking mode
     * had cached about its floor. Unreal has the same seam and closes it in
     * {@code UpdateWorkingStateFromSyncState}, which notices the sync state's mode no longer
     * matches the machine's and calls {@code SetModeImmediately}.
     *
     * <p>{@code state.modeId} is expected to already hold the <i>new</i> id; {@code from} is what
     * it held before. Does nothing when they are the same, unless {@code reenter} — then the mode
     * is left and entered again, which is the whole content of a re-entry.
     *
     * <p>In Unreal's order ({@code MovementModeStateMachine.cpp:858-890}): the id is already the new
     * one when the old mode is told, and the change is recorded between the old mode's
     * {@code Deactivate} and the new one's {@code Activate}, so the mode being entered can read what
     * brought it there.
     */
    public static void enterModeAfterWrite(MoveState state, ModeTable modes, String from,
                                           boolean reenter, MoveEnv env, int tick) {
        if (!reenter && from.equals(state.modeId)) {
            return;
        }
        MovementMode leaving = modes.get(from);
        if (leaving != null) {
            leaving.onExit(state, state.modeId, env);
        }
        recordModeChange(env.rollbackBlackboard, state.modeId, from, tick);
        MovementMode entering = modes.get(state.modeId);
        if (entering != null) {
            entering.onEnter(state, from, env);
        }
        // and then everything listening, as Unreal broadcasts after Activate
        // (MovementModeStateMachine.cpp:891)
        if (env.modeChanged != null) {
            env.modeChanged.changed(from, state.modeId);
        }
    }

    /**
     * @param requested whether a request brought the body here (a layered move's preferred mode)
     *                  rather than a rule or the mode itself — see {@link MoveState#modeRequested}
     */
    private static void switchMode(MoveState state, ModeTable modes, String next, MoveEnv env,
                                   int tick, boolean requested) {
        String previous = state.modeId;
        state.modeId = next;
        state.modeRequested = requested;
        enterModeAfterWrite(state, modes, previous, false, env, tick);
    }

    /**
     * Leaves the change on the rollback blackboard — Unreal's state machine writes its
     * {@code LastModeChangeRecord} there as it switches ({@code MovementModeStateMachine.cpp:867-877}).
     * Public for the other place a mode changes: an instant effect, applied before the step.
     */
    public static void recordModeChange(RollbackBlackboard board, String to, String from, int tick) {
        board.trySet(CommonBlackboard.LAST_MODE_CHANGE_RECORD, new ModeChangeRecord(to, from, tick));
    }

    /**
     * <b>Sweeps a delta given in a body's frame</b> (doc 43): turns it into the world, has the real
     * executor move it there — told which way is up, so the contact flags come back about the
     * body's up ({@link MoveExecutor#sweep(Vector3f, org.joml.Vector3fc, SweepResult)}) — and turns
     * what moved back.
     */
    static final class FrameExecutor implements MoveExecutor {
        private MoveExecutor inner;
        private final Vector3f up = new Vector3f();
        private final Vector3f world = new Vector3f();

        FrameExecutor wrap(MoveExecutor inner, org.joml.Vector3fc up) {
            this.inner = inner;
            this.up.set(up);
            return this;
        }

        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            inner.sweep(MovementUtils.localToWorld(up, world.set(delta)), up, out);
            MovementUtils.worldToLocal(up, out.moved);
        }

        @Override
        public float floorBelow(float maxDistance) {
            return inner.floorBelow(maxDistance, up);
        }

        @Override
        public boolean isFree(Vector3f offset) {
            return inner.isFree(MovementUtils.localToWorld(up, world.set(offset)));
        }

        @Override
        public void putDown(float distance, SweepResult out) {
            inner.putDown(distance, up, out);
            MovementUtils.worldToLocal(up, out.moved);
        }
    }

    /**
     * Per-mover reusable buffers. One of these lives beside the state, not on the stack.
     *
     * <p>In C++ these would be locals and Unreal has no equivalent; they exist because a thousand
     * movers at twenty ticks a second is twenty thousand allocations a second otherwise. That is the
     * whole of it — nothing here is a concept.
     *
     * <p>{@link #slice} is the solver's own, and must not be the same object the caller passes in as
     * the input: {@link #step} narrows its {@code dt} to the part of the tick the current mode is
     * simulating, and a caller that handed over its only buffer would find its input silently
     * rewritten by the time the call returned.
     */
    public static final class Scratch {
        /** The portion of the tick handed to one mode. Written by {@link #step}, not by the caller. */
        public final MoveInput slice = new MoveInput();
        /**
         * How this mover's proposals are combined — the mover's own {@link MovementMixer}, Unreal's
         * {@code UMoverComponent::MovementMixer}. A default one until the caller hands another over.
         */
        public MovementMixer mixer = new MovementMixer();
        /**
         * Unreal's {@code ProcessGeneratedMovement}: the last say over a slice's proposal, after the
         * modes and the layered moves, before it is executed. Null for none.
         */
        @org.jetbrains.annotations.Nullable
        public ProcessGeneratedMovement processGeneratedMovement;
        /**
         * Whether an instant effect put the body in a mode before this tick — Unreal's
         * {@code bModeSetFromInstantEffect}, which a layered move's preferred mode does not
         * overrule. Set by the caller that applied the effects; the first slice reads it.
         */
        public boolean modeSetByInstantEffect;
        /**
         * What the modifiers' {@code onPreMovement}/{@code onPostMovement} are handed — the caller's,
         * when it has one to say more than the state: the mover's own knows whether the tick is a
         * replay, and a trajectory prediction says it always is. Null for "a lived tick of the state
         * being stepped", which is every test's and needs nothing set.
         */
        @org.jetbrains.annotations.Nullable
        public MovementModifier.Context modifierContext;
        private final StateOnly stateOnly = new StateOnly();
        /** The platform's carry, turned into the body's frame. */
        final Vector3f carry = new Vector3f();
        /** Sweeps what a mode proposes in the body's frame — see {@link FrameExecutor}. */
        final FrameExecutor frame = new FrameExecutor();

        MovementModifier.Context hooksFor(MoveState state) {
            if (modifierContext != null) {
                return modifierContext;
            }
            stateOnly.state = state;
            return stateOnly;
        }

        private static final class StateOnly implements MovementModifier.Context {
            MoveState state;

            @Override
            public MoveState state() {
                return state;
            }
        }
        public final ProposedMove proposed = new ProposedMove();
        /** Where the layered moves' combination is built, before it is merged into {@link #proposed}. */
        public final ProposedMove layered = new ProposedMove();
        /** Handed to a {@link TurnGenerator} to write into, so asking one allocates nothing. */
        final org.joml.Vector3f turn = new org.joml.Vector3f();
        /** The facing asked for, {@code (pitch, yaw, roll)} — see {@code MovementUtils.intendedOrientation}. */
        final org.joml.Vector3f target = new org.joml.Vector3f();
        /** Wraps the caller's executor so the state's location keeps up — see {@link LocationTracker}. */
        final LocationTracker tracker = new LocationTracker();
        public final MoveExecutor.SweepResult sweep = new MoveExecutor.SweepResult();
        /**
         * This tick's settings, derived from the authored ones by the active modifiers.
         *
         * <p>⚠️ Scratch, deliberately. The authored settings are what an author configured and are
         * never written; a modifier changes a <b>copy</b> that is rebuilt every tick, which is why
         * a modifier needs no cleanup and why a rollback cannot leave one half-applied. See
         * {@code MovementModifier}.
         */
        public final SharedSettings effective = new SharedSettings();
    }

    /**
     * <b>Starts and ends modifiers, then derives this tick's settings from them.</b>
     *
     * <p>Once per tick and before the substep loop, which is the same placement the instant effect
     * channel gets and for a related reason: the settings a tick runs under must not change
     * part-way through it, or a mode that took two substeps would run under two different sets and
     * which ones would depend on how the tick happened to be divided.
     *
     * @return the settings the tick should use — {@code authored} itself when nothing is active,
     *         so the ordinary case costs one branch and no copy
     */
    public static SharedSettings deriveSettings(MoveState state, float dt, SharedSettings authored,
                                              Scratch scratch, MovementModifier.Context context) {
        if (state.modifiers.isEmpty()) {
            return authored;
        }
        state.modifiers.flush(dt, context);
        if (state.modifiers.activeCount() == 0) {
            return authored;
        }
        state.modifiers.deriveSettings(authored, scratch.effective, state);
        return scratch.effective;
    }
}

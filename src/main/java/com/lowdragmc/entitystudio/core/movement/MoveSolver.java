package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator;
import com.lowdragmc.entitystudio.core.movement.turn.TurnOverrideIntentBlock;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * One tick of movement: decide, execute, and switch modes if the mode says so.
 *
 * <p>{@link #step} is a pure function of its arguments: no clock, no world, no RNG, no static mutable state. The only
 * way out is the {@link MoveExecutor} and the only way in is {@link MoveEnv}. Prediction is "restore an old state and
 * replay the inputs since", and each of those exclusions is a way a replay could answer differently from the original
 * run.
 *
 * <p>It knows nothing about legs, floors or jumping: those live in the modes that have them and the
 * {@link MoveStateBlock}s they declare, so a flying sword runs through this same function and pays for none of it.
 *
 * <p>The mode loop is Unreal's sub-step loop ({@code MovementModeStateMachine}): a mode that decides mid-tick it is
 * the wrong mode hands the time it did not spend to its successor, and a transition takes a slice before its mode has
 * spent any of it. The shipped modes spend their whole slice (vanilla's collision leaves none unspent), so they hand
 * on nothing.
 */
public final class MoveSolver {

    /**
     * Cap on mode changes within one tick. Two modes can each conclude the other should run (walking finds no floor
     * and asks for falling, falling finds one and asks for walking, on a surface marginal for both); uncapped, that is
     * an infinite loop inside a tick, which looks like the server hanging. Unreal guards the loop differently: it
     * counts sub-steps that handed their whole slice back, ten in a row by default ({@code MaxTimesToRefundSubstep}),
     * then spends the slice anyway. Counting changes catches the same spin.
     */
    public static final int MAX_MODE_CHANGES = 8;

    /** What "nothing is steering this body" writes into the state's intent. */
    private static final Vector3f ZERO_INTENT = new Vector3f();
    /** A body's up, in its own frame — see where the solver turns into it. */
    private static final Vector3fc LOCAL_UP = new Vector3f(0f, 1f, 0f);

    /**
     * Turns what a mode works with — the state's velocity, the stick, the proposal — into the body's
     * frame or back out (doc 43). Nothing when the body's up is the world's.
     */
    private static void intoFrame(MoveState state, Scratch scratch, Vector3fc up, boolean turned, boolean toLocal) {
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

    private MoveSolver() {}

    /**
     * Advances {@code state} by one input.
     *
     * @param scratch reusable buffers, so a thousand movers do not allocate a thousand times
     */
    public static void step(
            MoveState state,
            MoveInput input,
            MoveEnv env,
            SharedSettings settings,
            ModeTable modes,
            MoveExecutor executor,
            Scratch scratch) {
        // which way is up and what pulls, before anything asks — Unreal's GetUpDirection and
        // GetGravityAcceleration. After the instant effects, which run before the step and may have just changed
        // the override
        env.resolveGravity(state.gravity);
        // what a tag the state names means is this table's modes
        env.tags.bind(modes);
        // Resolved once rather than per slice, so the null checks are one rule rather than four that could
        // disagree. Null is not a fault: it is a mover whose modes declared no shared numbers (Unreal's
        // FindSharedSettings returning nullptr), and the solver then has no opinion about turning or planes.
        CharacterMovementSettings character = settings.characterMovement();
        PlanarConstraintSettings plane = settings.get(PlanarConstraintSettings.TYPE);
        boolean constrained = plane != null && plane.constrainToPlane;

        float remaining = input.dt;
        int changes = 0;
        /** Which pass of the loop this is — Unreal's SubStepCount, which bFirstSubStepOnly reads. */
        int slice = 0;
        // what counts ticks counts this one, once, however many slices it is cut into
        state.beginTick(input, env);
        // every sweep below goes through this, so the state's location stays true across a sliced tick for the plane
        // constraint to read (see LocationTracker)
        MoveExecutor tracked = scratch.tracker.begin(executor, state);

        // The platform's turn, before anything looks at the facing: a body carried by a rotating base is turned by
        // it, as Unreal turns the component's quaternion in ApplyMovementBaseChange. The facing only: Unreal keeps
        // the world velocity while carrying a body ("keep same velocity"), and so does this (turning it too was
        // ours); a rider walking across a turning deck is walked by its own input. Once, before the loop: the tick's
        // turn happened once, however the tick is divided. Applied to the facing rather than proposed as an angular
        // velocity, because the body did not do it: a turn generator now pointing somewhere new turns back toward
        // its target from there, and a body asked for no facing keeps the platform's rotation, both as they should.
        if (env.baseCarryYaw != 0f) {
            state.yaw = MovementUtils.wrapDegrees(state.yaw + env.baseCarryYaw);
        }

        // Carried by what the body stands on, in a sweep of its own before the modes run — Unreal's
        // ApplyMovementBaseChange, which moves a based body out of band and sweeps "in case the base movement pushes
        // us into an obstacle". Not folded into the mode's step, as it once was: a mode reads what it sweeps as its
        // own movement, so a rider walking against a platform's travel who brushed a wall turned its velocity round
        // to the platform's speed, the wrong way. Along the plane for a constrained body: a plane a platform can
        // carry you off is not one. Through the base (MOVECOMP_IgnoreBases): it moved first, so a deck rising under
        // its rider would otherwise stop the carry that follows it.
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

            // what was asked for, folded into the state before anything reads it. Stance (crouching, sprinting)
            // follows from the request and three things need it: the mode scaling speed by it, the watcher animating
            // it, the replay reproducing it. Here rather than in each mode, for the reason the default turn below is
            state.observeInput(scratch.slice, env);
            // Unreal's OnPreMovement, at the top of every sub-step — after the stance above, so a
            // modifier may overrule it for the slice it is about to run in
            MovementModifier.Context hooks = scratch.hooksFor(state);
            state.modifiers.preMovement(hooks, scratch.slice);

            // The running mode's own rules, then the ones that hold whatever runs, before the mode gets the slice:
            // "you are in deep water" has to beat whatever walking was about to do, and a rule asked only after the
            // mode moved the entity would spend a tick on the wrong physics. (Before the mode generates, too, where
            // Unreal asks after — MoveTransition says why.)
            boolean firstSlice = slice == 0;
            String forced = transitionTo(state, scratch.slice, env, settings, modes, slice);
            slice++;
            if (forced != null) {
                changes++;
                if (forced.equals(state.modeId)) {
                    // a rule allowing re-entry named the running mode: out and back in, so the mode starts over
                    // (MoveTransition.allowModeReentry). A rule re-entered it, so it is the rules' now
                    state.modeRequested = false;
                    enterModeAfterWrite(state, modes, state.modeId, true, env, input.tick);
                } else {
                    switchMode(state, modes, forced, env, input.tick, false);
                }
                // Unreal ends every sub-step with OnPostMovement, one a transition took included
                state.modifiers.postMovement(hooks, scratch.slice);
                continue; // no time consumed: the new mode gets the whole remaining slice
            }

            MovementMode mode = modes.get(state.modeId);
            if (mode == null) {
                // an id nothing registered: stay put rather than throw. A prefab naming a mode this installation
                // does not have is inert, not fatal to the entity's tick
                state.modifiers.postMovement(hooks, scratch.slice);
                return;
            }

            // Into the body's frame (doc 43) until the mode has simulated: velocity and stick turned so the body's up
            // is +y. Every move and mode then does its arithmetic as always (y vertical, x and z the ground) whichever
            // way the body stands, and the proposal is swept through an executor that turns it back into the world.
            // Unreal writes each mode against its UpDirection instead (projections everywhere); turning the frame
            // once gets the same answer from the modes as they are, a third party's included that never heard of
            // gravity turning. With the world's up nothing turns, to the bit.
            Vector3fc up = env.up;
            boolean turned = !MovementUtils.isWorldUp(up);
            if (turned) {
                MovementUtils.worldToLocal(up, state.velocity);
                MovementUtils.worldToLocal(up, scratch.slice.intent);
            }

            // Layered moves first, the mode second, then mixed — Unreal's order, and it has to be: a move that
            // overrides everything must be able to stop the mode being asked at all, and a move that prefers a mode
            // must put the body in it before that mode is asked. Both mixing steps are the mover's MovementMixer's,
            // as Unreal's are.
            MovementMixer mixer = scratch.mixer;
            scratch.layered.reset();
            boolean layered = state.layered.generate(state, scratch.slice, env, settings, mixer, scratch.layered);

            // A layered move's preferred mode, taken up before the mode is asked, so the mode that generates this
            // slice is the one the move wanted — Unreal's SetModeImmediately, and like it only on the move's first
            // slice (the group clears it after, so a jump that lands can walk), and not when an instant effect
            // already put the body in a mode this slice, the more specific instruction.
            String preferred = layered ? scratch.layered.requestedMode : null;
            if (preferred != null
                    && !(firstSlice && scratch.modeSetByInstantEffect)
                    && modes.has(preferred)
                    && !preferred.equals(state.modeId)) {
                changes++;
                switchMode(state, modes, preferred, env, input.tick, true);
                mode = modes.get(state.modeId);
            }

            scratch.proposed.reset();

            // The turn is filled in before the mode is asked, so a mode with no opinion about facing still turns and
            // one with an opinion overwrites it; asking every mode to remember is a rule the fourth mode somebody
            // writes silently does not follow. The mode's own generator wins when it has one, Unreal's shape exactly:
            // WalkingMode's ComputeControlledGroundMove fills in a turn from the shared helper, then
            // `if (TurnGenerator) { AngularVelocity = Execute_GetTurn(...) }` replaces it. Absent means "use the
            // default", hence a nullable slot rather than one pre-filled with a linear generator.
            //
            // The generator is asked whenever there is one, with no gate in front, as in Unreal. The gate once here
            // (`turnBody`) existed because a LeashedTurnGenerator given its own facing as target still drags the
            // body to the edge of the leash, which is the leash doing its job (vanilla drags a standing body after
            // its head too). A body that must not turn has no generator that turns it and asks for no facing.
            Vector3f target = MovementUtils.intendedOrientation(state, scratch.slice, settings, env.up, scratch.target);
            TurnGenerator turning = mode.turnGenerator();
            // a Turn Window's rate, when one was open as the request was made (TurnOverride): the facing it wrote into
            // the request, at its own rate, in place of the mode's rate and its generator — a leash would pin "the
            // camera steers the laser" to the edge of itself
            TurnOverrideIntentBlock override = scratch.slice.peekIntentBlock(TurnOverrideIntentBlock.TYPE);
            if (override != null) {
                Vector3f turn = MovementUtils.angularVelocityToward(
                        state, target, override.rate, scratch.slice.dt, scratch.turn);
                scratch.proposed.angularPitch = turn.x;
                scratch.proposed.angularYaw = turn.y;
                scratch.proposed.angularRoll = turn.z;
            } else if (turning == null) {
                if (character != null) {
                    Vector3f turn = MovementUtils.angularVelocityToward(
                            state, target, character.turningRate, scratch.slice.dt, scratch.turn);
                    scratch.proposed.angularPitch = turn.x;
                    scratch.proposed.angularYaw = turn.y;
                    scratch.proposed.angularRoll = turn.z;
                }
            } else {
                Vector3f turn = turning.getTurn(
                        target.y,
                        target.x,
                        target.z,
                        state,
                        scratch.slice,
                        env,
                        settings,
                        scratch.slice.dt,
                        scratch.proposed,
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
                mixer.mixProposedMoves(scratch.layered, LOCAL_UP, scratch.slice.dt, settings, scratch.proposed);
            }
            // and what a move that ended this tick asked to leave behind: after the mixing, and unconditionally, since
            // on the tick a move ends the group usually contributed nothing (the move was dropped before generating),
            // and gated on a contribution finish velocity would fire only when another move happened to be running.
            // Unreal applies it in the same place, just before executing the combined move
            state.layered.applyFinishVelocity(scratch.proposed, scratch.slice.dt);

            // Unreal's ProcessGeneratedMovement: the last word on the proposal before it is executed, after the modes
            // and the layered moves
            if (scratch.processGeneratedMovement != null) {
                // handed the world, as Unreal hands it: out of the body's frame and back
                intoFrame(state, scratch, up, turned, false);
                scratch.processGeneratedMovement.process(state, scratch.slice, scratch.proposed);
                intoFrame(state, scratch, up, turned, true);
            }

            // the plane, on what is about to be executed — Unreal's ConstrainDirectionToPlane and
            // SnapUpdatedComponentToPlane, both here. After everything that proposes motion, so a layered move, a mode
            // and a finish velocity are constrained alike; applied before the merge, any override could step out of it
            if (constrained) {
                // the plane is the world's, and so is where the body is
                scratch.proposed.intoFrame(up, false);
                constrainToPlane(state, scratch.proposed, plane);
                scratch.proposed.intoFrame(up, true);
            }

            mode.simulate(
                    state,
                    scratch.slice,
                    env,
                    settings,
                    scratch.proposed,
                    turned ? scratch.frame.wrap(tracked, up) : tracked,
                    scratch.sweep);
            // still in the body's frame, as the stick and the sweep both are
            state.observeMove(scratch.slice, scratch.sweep);

            // out of the body's frame: the velocity back into the world, and the proposal with it, for what reads it
            // below
            intoFrame(state, scratch, up, turned, false);

            // what the body decided it was trying to do, kept so it replicates (MoveState.moveDirectionIntent).
            // After simulate, so a mode that revised its own intent while moving is the one recorded
            state.moveDirectionIntent.set(
                    scratch.proposed.hasDirectionIntent ? scratch.proposed.directionIntent : ZERO_INTENT);

            String next = scratch.proposed.requestedMode;
            boolean staying = next == null || next.equals(state.modeId) || !modes.has(next);

            // what the mode hands on, held to the slice it had — Unreal's clamp, compared in FMath::Clamp's order so a
            // NaN hands the whole slice on, as it does there. A mode that handed on more than it was given ran the
            // tick long, and one that handed on NaN turned the body by NaN
            float handedOn = scratch.proposed.remainingDt < remaining ? scratch.proposed.remainingDt : remaining;
            handedOn = handedOn > 0f ? handedOn : 0f;
            // for the part of the tick this mode actually simulated, and no more: a mode that hands
            // half the tick to its successor has turned the body for half a tick
            float consumed = staying ? remaining : remaining - handedOn;
            state.yaw = MovementUtils.wrapDegrees(state.yaw + scratch.proposed.angularYaw * consumed);
            state.pitch = MovementUtils.wrapDegrees(state.pitch + scratch.proposed.angularPitch * consumed);
            state.roll = MovementUtils.wrapDegrees(state.roll + scratch.proposed.angularRoll * consumed);
            // and the rate it turned at, kept so it replicates (MoveState.angularVelocityDegrees). The proposal's, not
            // (new − old) / dt: those differ on a sliced tick, and the proposal is what the body was turned by.
            state.angularVelocityDegrees.set(
                    scratch.proposed.angularPitch, scratch.proposed.angularYaw, scratch.proposed.angularRoll);

            // Nothing reaches in after the turn: the facing is what the turn generator produced, as in Unreal, where
            // a turn is the angular velocity and nothing else. The body/look leash that used to clamp the result here
            // is LeashedTurnGenerator now, the same clamp on the mode an author picks it for rather than a dial every
            // prefab carried.

            if (staying) {
                // Unreal's OnPostMovement ends the sub-step
                state.modifiers.postMovement(hooks, scratch.slice);
                return; // the mode consumed the whole slice, or asked for one this mover lacks
            }
            // the moves were aged by the whole slice before anyone knew the mode would hand some of
            // it on; the next slice ages them by that part again
            state.layered.handBack(remaining - consumed);
            remaining = handedOn;
            changes++;
            switchMode(state, modes, next, env, input.tick, false);
            // after the change, as Unreal orders it (AdvanceToNextMode, then OnPostMovement): the same side of it a
            // transition's slice is on
            state.modifiers.postMovement(hooks, scratch.slice);
            if (consumed <= 0f && remaining >= input.dt) {
                // a mode that switched without consuming any time: allowed once; the change counter stops a spin
                remaining = Math.max(0f, remaining - 1e-6f);
            }
        }
    }

    /**
     * Holds a constrained body on its plane, both halves in one place.
     *
     * <p>Taking the off-plane component out of the proposal stops a body leaving the plane but does nothing for one
     * already off it, and something always is: vanilla's collision slides it along a wall, a boat or entity shoves it,
     * a piston pushes it, an instant effect teleports it, none through a proposal. The pull-back needs a position; it
     * lived in a runtime executor wrapper reading the entity (two files, two moments, half-testable without a world)
     * until the state got a location.
     *
     * <p>Folded into the step rather than snapped: the correction is added to the displacement about to be swept, so a
     * body far off its plane is pulled back as far as the world allows and stopped by whatever is between, rather than
     * teleported into a wall.
     *
     * <p>The velocity as well as the step: it becomes {@code state.velocity}, and an off-plane component left in would
     * build up speed the body may never use, then spend it all the instant the constraint was lifted.
     */
    private static void constrainToPlane(MoveState state, ProposedMove proposed, PlanarConstraintSettings plane) {
        Vector3f normal = plane.planeConstraintNormal;
        MovementUtils.projectOntoPlane(proposed.velocity, normal);
        MovementUtils.projectOntoPlane(proposed.delta, normal);
        float off = MovementUtils.offPlane(
                state.locationX(), state.locationY(), state.locationZ(), normal, plane.planeConstraintOffset);
        if (off != 0f) {
            proposed.delta.x -= normal.x * off;
            proposed.delta.y -= normal.y * off;
            proposed.delta.z -= normal.z * off;
        }
    }

    /**
     * The first rule that wants a different mode, or null — the running mode's own rules, then the table's (Unreal's
     * order).
     *
     * <p>Priority is the order of those lists, not a veto: a rule naming the running mode is no match
     * ({@link #firstMatch}), so "flight holds" does not silence anything below it. What outranks what is decided by
     * placing a rule first on the modes it should outrank — see {@link MovementModes#character}.
     *
     * <p>A rule naming a mode this mover does not have is skipped, neither obeyed nor fatal: one rule is shared by
     * movers with different tables, so a landlocked mover carrying "deep water means swim" falls through to what it
     * can do. Both skips also stop the loop above spinning: a rule that keeps saying "swim" while swimming would burn
     * the change budget every tick.
     */
    private static String transitionTo(
            MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ModeTable modes, int slice) {
        String next = firstMatch(
                modes.transitionsOf(state.modeId), state.modeId, state, input, env, settings, modes, slice, true);
        return next != null
                ? next
                : firstMatch(modes.transitions(), state.modeId, state, input, env, settings, modes, slice, true);
    }

    /**
     * Whether putting the body in {@code modeId} would be undone before it moves — its rules, then the table's, asked
     * as the first slice would ask them, nothing triggered.
     *
     * <p>The question a request's suggested mode is put to before it is taken. A client fills that in and the server
     * simulates from it, so without the question a client names its mode, and one the rules would send straight back
     * still runs its {@code onEnter} (flight's clears {@code grounded}, and a jump taken on the same tick loses its
     * take-off). Stricter than Unreal, which queues the suggestion unchecked.
     *
     * <p>Asked as a body that entered by suggestion would be (not requested), whatever brought it into its current
     * mode: {@link MoveState#modeRequested} describes the running mode, and carried into the question it would let
     * flight's rule pass a client's "flying" for a body the game had put somewhere by request.
     */
    public static boolean wouldLeave(
            String modeId, MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ModeTable modes) {
        boolean requested = state.modeRequested;
        state.modeRequested = false;
        try {
            return firstMatch(modes.transitionsOf(modeId), modeId, state, input, env, settings, modes, 0, false) != null
                    || firstMatch(modes.transitions(), modeId, state, input, env, settings, modes, 0, false) != null;
        } finally {
            state.modeRequested = requested;
        }
    }

    /**
     * The first rule in {@code rules} that names a mode to go to from {@code running} — triggered
     * when {@code trigger} says so — or null.
     *
     * <p>A rule naming the running mode is not a match unless it allows re-entry, and the rules after it are still
     * asked (Unreal: {@code if (NextMode != CurrentModeName || bAllowModeReentry)}, else carry on). Ending the search
     * there, as this once did, made a rule that merely agreed with the current mode a veto over every rule after it.
     */
    private static String firstMatch(
            List<MoveTransition> rules,
            String running,
            MoveState state,
            MoveInput input,
            MoveEnv env,
            SharedSettings settings,
            ModeTable modes,
            int slice,
            boolean trigger) {
        for (int i = 0; i < rules.size(); i++) { // indexed: no iterator, twenty times a second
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
                if (env.transitionTriggered != null) {
                    env.transitionTriggered.triggered(rule, running, next);
                }
            }
            return next;
        }
        return null;
    }

    /**
     * Enters a mode properly, with the {@code onExit}/{@code onEnter} the modes are entitled to.
     *
     * <p>For callers that changed {@link MoveState#modeId} by writing it, as an instant effect does
     * ({@code ApplyVelocityEffect.forceMode}, {@code JumpImpulseEffect}). Writing the field alone skips both hooks: the
     * mode left never tidies up and the mode entered never initialises, so a body launched out of walking keeps what
     * walking had cached about its floor. Unreal closes the same seam in {@code UpdateWorkingStateFromSyncState},
     * which notices the sync state's mode no longer matches the machine's and calls {@code SetModeImmediately}.
     *
     * <p>{@code state.modeId} already holds the new id; {@code from} is what it held before. Nothing when they are the
     * same, unless {@code reenter}: then the mode is left and entered again.
     *
     * <p>In Unreal's order: the id is already the new one when the old mode is told, and the change is recorded between
     * the old mode's {@code Deactivate} and the new one's {@code Activate}, so the mode entered can read what brought
     * it there.
     */
    public static void enterModeAfterWrite(
            MoveState state, ModeTable modes, String from, boolean reenter, MoveEnv env, int tick) {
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
        if (env.modeChanged != null) {
            env.modeChanged.changed(from, state.modeId);
        }
    }

    /**
     * @param requested whether a request brought the body here (a layered move's preferred mode)
     *                  rather than a rule or the mode itself — see {@link MoveState#modeRequested}
     */
    private static void switchMode(
            MoveState state, ModeTable modes, String next, MoveEnv env, int tick, boolean requested) {
        String previous = state.modeId;
        state.modeId = next;
        state.modeRequested = requested;
        enterModeAfterWrite(state, modes, previous, false, env, tick);
    }

    /**
     * Leaves the change on the rollback blackboard, as Unreal's state machine writes its
     * {@code LastModeChangeRecord} there as it switches. Public for the other place a mode changes: an instant effect,
     * applied before the step.
     */
    public static void recordModeChange(RollbackBlackboard board, String to, String from, int tick) {
        board.trySet(CommonBlackboard.LAST_MODE_CHANGE_RECORD, new ModeChangeRecord(to, from, tick));
    }

    /**
     * Sweeps a delta given in a body's frame (doc 43): turns it into the world, has the real executor move it there,
     * told which way is up so the contact flags come back about the body's up
     * ({@link MoveExecutor#sweep(Vector3f, org.joml.Vector3fc, SweepResult)}), and turns what moved back.
     */
    static final class FrameExecutor implements MoveExecutor {
        private MoveExecutor inner;
        private final Vector3f up = new Vector3f();
        private final Vector3f world = new Vector3f();

        FrameExecutor wrap(MoveExecutor inner, Vector3fc up) {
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
     * Per-mover reusable buffers, living beside the state. In C++ these would be locals; they exist only because a
     * thousand movers at twenty ticks a second would otherwise be twenty thousand allocations a second. Nothing here
     * is a concept.
     *
     * <p>{@link #slice} is the solver's own and must not be the object the caller passes as the input: {@link #step}
     * narrows its {@code dt} to the part of the tick the current mode simulates, which would silently rewrite the
     * caller's input.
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
        @Nullable
        public ProcessGeneratedMovement processGeneratedMovement;
        /**
         * Whether an instant effect put the body in a mode before this tick — Unreal's
         * {@code bModeSetFromInstantEffect}, which a layered move's preferred mode does not
         * overrule. Set by the caller that applied the effects; the first slice reads it.
         */
        public boolean modeSetByInstantEffect;
        /**
         * What the modifiers' {@code onPreMovement}/{@code onPostMovement} are handed, when the caller has more to
         * say than the state: the mover's own knows whether the tick is a replay, and a trajectory prediction says it
         * always is. Null for "a lived tick of the state being stepped", which is every test's.
         */
        @Nullable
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
        final Vector3f turn = new Vector3f();
        /** The facing asked for, {@code (pitch, yaw, roll)} — see {@code MovementUtils.intendedOrientation}. */
        final Vector3f target = new Vector3f();
        /** Wraps the caller's executor so the state's location keeps up — see {@link LocationTracker}. */
        final LocationTracker tracker = new LocationTracker();

        public final MoveExecutor.SweepResult sweep = new MoveExecutor.SweepResult();
        /**
         * This tick's settings, derived from the authored ones by the active modifiers. Scratch on purpose: the
         * authored settings are never written; a modifier changes a copy rebuilt every tick, so it needs no cleanup
         * and a rollback cannot leave one half-applied. See {@code MovementModifier}.
         */
        public final SharedSettings effective = new SharedSettings();
    }

    /**
     * Starts and ends modifiers, then derives this tick's settings from them. Once per tick, before the sub-step loop
     * (where the instant effects go too): the settings must not change part-way through a tick, or a mode that took
     * two sub-steps would run under two sets, chosen by how the tick happened to be divided.
     *
     * @return the settings the tick should use — {@code authored} itself when nothing is active,
     *         so the ordinary case costs one branch and no copy
     */
    public static SharedSettings deriveSettings(
            MoveState state, float dt, SharedSettings authored, Scratch scratch, MovementModifier.Context context) {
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

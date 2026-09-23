package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator;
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
 * <p>The mode loop mirrors Unreal's {@code StartNewPhysics}: a mode that decides mid-tick it is the
 * wrong mode hands the remaining time to its successor, so walking off a ledge falls for the rest of
 * the tick instead of hanging in the air until the next one.
 */
public final class MoveSolver {

    /**
     * Cap on mode changes within one tick.
     *
     * <p>Two modes can each conclude the other should be running — walking finds no floor and asks
     * for falling, falling finds a floor and asks for walking, on a surface that is marginal for
     * both. Without a cap that is an infinite loop inside a tick, which presents as the server
     * hanging rather than as anything about movement. Unreal caps the same loop for the same reason.
     */
    public static final int MAX_MODE_CHANGES = 8;

    /** What "nothing is steering this body" writes into the state's intent. */
    private static final org.joml.Vector3f ZERO_INTENT = new org.joml.Vector3f();

    private MoveSolver() {
    }

    /**
     * Advances {@code state} by one input.
     *
     * @param scratch reusable buffers, so a thousand movers do not allocate a thousand times
     */
    public static void step(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings,
                            ModeTable modes, MoveExecutor executor, Scratch scratch) {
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
        /** Whether this tick's based-movement carry has been spent — see where it is applied. */
        boolean carried = false;
        // Every sweep below goes through this, so the state's location stays true across a sliced
        // tick — which the plane constraint reads. See LocationTracker.
        MoveExecutor tracked = scratch.tracker.begin(executor, state);

        // ⭐ The platform's turn, before anything else looks at the facing. A body carried by a
        // rotating base is turned by it — Unreal does this to the component's quaternion in
        // ApplyMovementBaseChange — and the velocity turns with it, so a rider walking across a
        // turning boat keeps walking across the boat instead of off the side of it.
        //
        // ⚠️ Before the loop and once, not per slice, for the same reason the carry below is: the
        // whole tick's turn happened once, whatever the tick is divided into.
        //
        // ⚠️ It is applied to the body's facing rather than proposed as an angular velocity,
        // because it is not something the body did: a turn generator that finds itself pointing
        // somewhere new will turn back toward its target from there, which is exactly right, and
        // a body that was asked for no facing keeps the platform's rotation — its current facing
        // is its target — which is also exactly right.
        if (env.baseCarryYaw != 0f) {
            state.yaw = MovementUtils.wrapDegrees(state.yaw + env.baseCarryYaw);
            MovementUtils.rotateYaw(state.velocity, env.baseCarryYaw);
        }

        while (remaining > 1e-6f && changes <= MAX_MODE_CHANGES) {
            scratch.slice.copyFrom(input);
            scratch.slice.dt = remaining;

            // What was asked for, folded into the state, before anything reads it. Stance —
            // crouching, sprinting — is a fact about the body that follows from the request and that
            // three different things need: the mode that scales speed by it, the watcher across the
            // map that animates it, and the replay that reproduces it. Doing it here rather than in
            // each mode is the same call as the default angular velocity below, for the same reason.
            state.observeInput(scratch.slice);
            // Unreal's OnPreMovement, at the top of every sub-step — after the stance above, so a
            // modifier may overrule it for the slice it is about to run in
            MovementModifier.Context hooks = scratch.hooksFor(state);
            state.modifiers.preMovement(hooks, scratch.slice);

            // The running mode's own rules, then the ones that hold whatever runs, evaluated before
            // the mode gets the slice. Deliberately first: "you are in deep water" has to beat
            // whatever walking was about to do, and a rule that only got a say after the mode had
            // already moved the entity would spend a tick doing the wrong physics before correcting.
            // (Before the mode GENERATES, too, where Unreal asks after — see MoveTransition for why.)
            String forced = transitionTo(state, scratch.slice, env, settings, modes, slice);
            slice++;
            if (forced != null) {
                changes++;
                if (forced.equals(state.modeId)) {
                    // a rule that allows re-entry, naming the mode that runs: out and back in, so
                    // the mode is told to start over — see MoveTransition.allowModeReentry
                    enterModeAfterWrite(state, modes, null, true);
                } else {
                    switchMode(state, modes, forced);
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
                    scratch.target);
            TurnGenerator turning = mode.turnGenerator();
            if (turning == null) {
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

            // Layered moves first, the mode second, then merged — Unreal's order in
            // MovementModeStateMachine, and it has to be this way round: a move that overrides
            // everything must be able to stop the mode being asked at all, and a mode that requested
            // a transition would otherwise have handed the tick away before the override was seen.
            scratch.layered.reset();
            MoveMixMode mix = state.layered.generate(state, scratch.slice, env, settings,
                    scratch.layered);

            if (mix == null || !mix.overridesEverything()) {
                mode.generateMove(state, scratch.slice, env, settings, scratch.proposed);
            }
            if (mix != null) {
                merge(scratch.proposed, scratch.layered, mix, scratch.slice.dt,
                        character != null && character.allowTurnDuringRootMotion);
            }
            // And what a move that ENDED this tick asked to leave behind — after the merge, and
            // ⚠️ unconditionally, because the tick a move ends on is a tick where `mix` is usually
            // null: the move was dropped before generating, so the group contributed nothing.
            // Gating this on `mix != null` would make finish velocity fire only in the rare case
            // where some other move happened to still be running. Unreal applies it in the same
            // place, MovementModeStateMachine, just before executing the combined move.
            state.layered.applyFinishVelocity(scratch.proposed, scratch.slice.dt);

            // ⭐ Carried by whatever the body is standing on — Unreal's based movement, folded into
            // the step so it is swept like everything else rather than teleported before it.
            //
            // ⚠️ Into the DELTA and not the velocity: step off a moving platform and you drop where
            // you were rather than being flung, because the platform was moving you and you were
            // not moving. Unreal leaves Velocity alone here for the same reason.
            //
            // ⚠️⚠️⚠️ ONCE per tick, on the first slice that actually runs — not once per slice.
            // A slice's dt is all the time that is LEFT, and a mode that hands some of it back has
            // already been given the whole of it: on a tick where a mode hands over half way the
            // slices' dts sum to MORE than the tick, so anything spent per slice is over-applied —
            // on exactly the ticks something interesting happened (stepping off a ledge, entering
            // water), which is the kind of error that reads as a twitch and gets blamed on the
            // animation.
            if (!carried && env.baseCarry.lengthSquared() > 0f) {
                scratch.proposed.delta.add(env.baseCarry);
                carried = true;
            }

            // ⭐ The plane, on what is about to be executed — Unreal's ConstrainDirectionToPlane
            // and SnapUpdatedComponentToPlane, both of them, here.
            //
            // ⚠️ After the carry, so a constrained body is not carried off its plane by a platform:
            // the constraint is absolute, and a plane something can push you out of is not one.
            // ⚠️ AFTER everything that proposes motion, so a layered move, a mode and a finish
            // velocity are all constrained alike; a constraint applied before the merge would be
            // one any override could step straight out of.
            if (constrained) {
                constrainToPlane(state, scratch.proposed, plane);
            }

            mode.simulate(state, scratch.slice, env, settings, scratch.proposed, tracked,
                    scratch.sweep);

            // ⭐ What the body decided it was trying to do, kept so it replicates — see
            // MoveState.moveDirectionIntent. Written after simulate, so a mode that revised its
            // own intent while moving is the one that is recorded.
            state.moveDirectionIntent.set(scratch.proposed.hasDirectionIntent
                    ? scratch.proposed.directionIntent : ZERO_INTENT);

            String next = scratch.proposed.requestedMode;
            boolean staying = next == null || next.equals(state.modeId) || !modes.has(next);

            // for the part of the tick this mode actually simulated, and no more: a mode that hands
            // half the tick to its successor has turned the body for half a tick
            float consumed = staying ? remaining
                    : Math.max(0f, remaining - scratch.proposed.remainingDt);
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

            // Unreal's OnPostMovement: moved and turned, and not yet in the mode it asked for
            state.modifiers.postMovement(hooks, scratch.slice);

            if (staying) {
                return;   // the mode consumed the whole slice, or asked for one this mover lacks
            }
            // the moves were aged by the whole slice before anyone knew the mode would hand some of
            // it on; the next slice ages them by that part again
            state.layered.handBack(remaining - consumed);
            remaining = Math.max(0f, scratch.proposed.remainingDt);
            changes++;
            switchMode(state, modes, next);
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
     * The first table-level rule that wants a different mode, or null.
     *
     * <p><b>A satisfied rule ends the scan, even when the mover is already in the mode it names.</b>
     * That is what makes the order rules are added an order of <i>priority</i> rather than a
     * tie-break for the one tick they disagree on. Without it, "you are flying" would be checked,
     * found true, found redundant — and then "you are in deep water" would be checked next and put a
     * creative-mode player into a swim. The failure only appears once two rules can hold at once,
     * which is why one rule survived without it.
     *
     * <p>A rule naming a mode this mover does not have is still <b>skipped rather than obeyed or
     * fatal</b>, and that asymmetry is deliberate: one rule is meant to be shared by movers with
     * different tables, so a landlocked mover carrying "deep water means swim" must fall through to
     * whatever else it does know how to do, not be silenced by a rule it cannot act on.
     *
     * <p>Both are also what stop the loop above spinning: without them a rule that keeps saying
     * "swim" while swimming would burn the change budget every tick.
     */
    private static String transitionTo(MoveState state, MoveInput input, MoveEnv env,
                                       SharedSettings settings, ModeTable modes, int slice) {
        // the running mode's own rules first, then the ones that hold whatever runs — Unreal's
        // order, MovementModeStateMachine.cpp:405-440
        String next = firstMatch(modes.transitionsOf(state.modeId), state, input, env, settings,
                modes, slice);
        return next != null ? next
                : firstMatch(modes.transitions(), state, input, env, settings, modes, slice);
    }

    /**
     * The first rule in {@code rules} that names a mode to go to, triggered — or null.
     *
     * <p>⚠️⚠️ A rule naming the <b>running</b> mode is not a match unless it allows re-entry, and
     * the rules after it are still asked (Unreal: {@code if (NextMode != CurrentModeName ||
     * bAllowModeReentry)}, else carry on). It used to end the search — "already there, and nothing
     * below may talk us out of it" — which made a rule that merely agreed with the current mode a
     * veto over every rule after it. That was ours.
     */
    private static String firstMatch(java.util.List<MoveTransition> rules, MoveState state,
                                     MoveInput input, MoveEnv env, SharedSettings settings,
                                     ModeTable modes, int slice) {
        for (int i = 0; i < rules.size(); i++) {   // indexed: no iterator, twenty times a second
            MoveTransition rule = rules.get(i);
            if (slice > 0 && rule.firstSubStepOnly) {
                continue;
            }
            String next = rule.evaluate(state, input, env, settings);
            if (next == null || !modes.has(next)) {
                continue;
            }
            if (next.equals(state.modeId) && !rule.allowModeReentry) {
                continue;
            }
            rule.onTrigger(state, state.modeId, next);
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
     * it held before. Does nothing when they are the same.
     */
    public static void enterModeAfterWrite(MoveState state, ModeTable modes, String from,
                                           boolean reenter) {
        if (!reenter && (from == null || from.equals(state.modeId))) {
            return;
        }
        // a re-entry leaves and enters the same mode, which is the whole content of one
        String left = from == null ? state.modeId : from;
        MovementMode leaving = modes.get(left);
        if (leaving != null) {
            leaving.onExit(state, state.modeId);
        }
        MovementMode entering = modes.get(state.modeId);
        if (entering != null) {
            entering.onEnter(state, left);
        }
    }

    private static void switchMode(MoveState state, ModeTable modes, String next) {
        MovementMode from = modes.get(state.modeId);
        MovementMode to = modes.get(next);
        if (from != null) {
            from.onExit(state, next);
        }
        String previous = state.modeId;
        state.modeId = next;
        if (to != null) {
            to.onEnter(state, previous);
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
    /**
     * Folds the layered moves' combined contribution into what the mode proposed.
     *
     * <p><b>Velocity and delta together, always.</b> {@code simulate} sweeps {@link
     * ProposedMove#delta} and then assigns {@link ProposedMove#velocity} to the state, so adjusting
     * one and not the other gives a body that moves by one number and reports the other — a
     * knockback that displaces nothing while the animation graph blends a hit reaction, or the
     * reverse. Both come from the same arithmetic here.
     *
     * <p>An override discards the mode's displacement entirely rather than adding to it, which also
     * discards whatever projection the mode applied — a walk flattens its delta onto the floor
     * plane, and a knockback that kept that flattening could not send a body up a slope. That is the
     * intent of an override and it is the reason the mix mode is a choice the shove makes.
     */
    // ⚠️ Package-private rather than private so the mixing rules can be tested directly. They are
    // the part of a tick with the most cases and the fewest observable symptoms — two of them were
    // silently wrong for months because the only shipped consumer happened not to exercise them.
    static void merge(ProposedMove proposed, ProposedMove layered, MoveMixMode mix, float dt,
                      boolean allowTurnDuringRootMotion) {
        if (mix.overridesVelocity()) {
            // ⚠️ The vertical survives when the mode asked it to. Without this, a montage that
            // carries a body horizontally also deletes the gravity the mode just computed, and a
            // character rolling off a ledge floats until the montage ends. Unreal keeps it for the
            // same reason, in ConstrainAnimRootMotionVelocity.
            float keepY = mix.keepsVerticalVelocity() ? proposed.velocity.y : layered.velocity.y;
            proposed.velocity.set(layered.velocity.x, keepY, layered.velocity.z);
            proposed.delta.set(proposed.velocity).mul(dt);
        } else {
            proposed.velocity.add(layered.velocity);
            proposed.delta.add(layered.velocity.x * dt, layered.velocity.y * dt,
                    layered.velocity.z * dt);
        }
        // ⚠️⚠️⚠️ The angular velocity follows the SAME rule as the linear one, which is Unreal's
        // MixProposedMoves in all three of its branches: additive adds it, every override takes
        // it. Gated on OVERRIDE_ALL — as this was — an authored graph that proposed a turn under
        // "Override Velocity" had the turn dropped here even after the layered group had kept it,
        // and an additive move could never contribute a turn at all.
        // ⚠️⚠️⚠️ Only when the layers actually proposed a turn, and the reason is historical rather
        // than current: a root motion move used to produce NO angular velocity while still mixing
        // as an override, so taking one unconditionally set the turn to zero for the length of
        // every roll and lunge — reported as "hold right, roll, and the body snaps back". It
        // extracts the clip's turn now, like Unreal's does, so the montage case no longer depends
        // on this flag. What still does is every OTHER kind of move: a knockback proposes a
        // velocity and has no opinion about facing, and erasing the mode's turn with its zero would
        // be the same bug from a different direction.
        // ⭐⭐⭐ ...unless the body is allowed to keep being turned while an animation carries it,
        // which is Unreal's bAllowPhysicsRotationDuringAnimRootMotion (default off). On, the two
        // compose — the mode's turn happened above, and the clip's rotation goes on top of it,
        // which is exactly what CharacterMovementComponent.cpp:3044-3056 does in those two
        // statements. ⚠️ Only for a turn that came out of an animation: a graph-authored move that
        // proposed one under an override chose that override and keeps it.
        if (layered.hasAngularVelocity) {
            boolean compose = mix == MoveMixMode.ADDITIVE_VELOCITY
                    || (allowTurnDuringRootMotion && layered.angularIsRootMotion);
            if (compose) {
                proposed.angularYaw += layered.angularYaw;
                proposed.angularPitch += layered.angularPitch;
                proposed.angularRoll += layered.angularRoll;
            } else {
                proposed.angularYaw = layered.angularYaw;
                proposed.angularPitch = layered.angularPitch;
                proposed.angularRoll = layered.angularRoll;
            }
        }
        // ⚠️ Intent is taken only when the layers actually have one — a knockback does not make a
        // body "want" to go anywhere, and overwriting the mode's intent with an empty one would
        // make a character being shoved animate as though it had stopped trying to walk.
        if (layered.hasDirectionIntent) {
            proposed.directionIntent.set(layered.directionIntent);
            proposed.hasDirectionIntent = true;
        }
        if (layered.requestedMode != null) {
            proposed.requestMode(layered.requestedMode, layered.remainingDt);
        }
    }

    public static final class Scratch {
        /** The portion of the tick handed to one mode. Written by {@link #step}, not by the caller. */
        public final MoveInput slice = new MoveInput();
        /**
         * What the modifiers' {@code onPreMovement}/{@code onPostMovement} are handed — the caller's,
         * when it has one to say more than the state: the mover's own knows whether the tick is a
         * replay, and a trajectory prediction says it always is. Null for "a lived tick of the state
         * being stepped", which is every test's and needs nothing set.
         */
        @org.jetbrains.annotations.Nullable
        public MovementModifier.Context modifierContext;
        private final StateOnly stateOnly = new StateOnly();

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

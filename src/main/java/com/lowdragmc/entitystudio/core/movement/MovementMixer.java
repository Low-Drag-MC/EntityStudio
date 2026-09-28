package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import org.joml.Vector3fc;

/**
 * <b>How proposals are combined</b> — Unreal's {@code UMovementMixer}
 * ({@code MovementMixer.h:17-49}): the layered moves into one another, and their combination into
 * what the mode proposed.
 *
 * <p>An object on the mover rather than rules in the solver, because Unreal makes it one — the
 * mover's {@code MovementMixer} is {@code EditAnywhere}, "typically set at BeginPlay" — and because
 * that is what lets a project change them. A game that wants two overriding moves to blend rather
 * than one to win, or a knockback to survive a dash, subclasses this and hands it to
 * {@code MovementComponent.setMovementMixer}, without an edit here or in the solver.
 *
 * <p><b>Per mover, and stateful for one round</b>: {@link #resetMixerState} clears the highest
 * priority seen so far before the layered moves of each slice are mixed, as Unreal's is.
 *
 * <h2>⚠️ Where this is not Unreal's, said here once</h2>
 * <ul>
 *   <li><b>A turn is overridden only by a move that has one</b> ({@link ProposedMove#hasAngularVelocity}).
 *       Unreal's override branches assign the angular velocity unconditionally, so a knockback that
 *       overrides the velocity also stops the body turning. Here a shove with no opinion about
 *       facing leaves the mode's turn alone — see that field for the report that made it so.</li>
 *   <li><b>The overrides take the velocity, the turn and the mode request</b>, not the whole
 *       proposal: Unreal's {@code OverrideAll} is {@code OutCumulativeMove = MoveStep}. Of what that
 *       copy carries, the mode request is taken as it takes it — the move's, or none — and the
 *       direction intent is not: it has its own rule here, below, and Unreal's too, and the
 *       whole-proposal copy is the only place Unreal lets an override erase an intent an earlier,
 *       higher-priority move had set.</li>
 *   <li><b>Ties go to the move that has been running longer, read off {@code elapsed}</b> rather
 *       than off a start time — see {@link #checkPriority}.</li>
 *   <li>{@link #mixProposedMoves} takes the slice's length, because a proposal here carries a
 *       displacement as well as a velocity, and the settings, for
 *       {@link CharacterMovementSettings#allowTurnDuringRootMotion} — a rule that is
 *       {@code UCharacterMovementComponent}'s, not Mover's — which a play may override for itself
 *       ({@link ProposedMove#rootMotionTurn}).</li>
 * </ul>
 */
public class MovementMixer {

    /**
     * The highest priority among the overriding moves mixed so far this round — Unreal's
     * {@code CurrentHighestPriority}. Cleared by {@link #resetMixerState}.
     */
    protected int currentHighestPriority;

    /**
     * How long the winning move of that priority has been running — Unreal's
     * {@code CurrentLayeredMoveStartTime}, read backwards; see {@link #checkPriority}.
     */
    protected float currentLongestRunning;

    public MovementMixer() {
        resetMixerState();
    }

    /**
     * <b>Folds one layered move's contribution into the running combination</b> — Unreal's
     * {@code MixLayeredMove} ({@code MovementMixer.cpp:17-95}).
     *
     * <p>The one part that is not obvious is worth stating: an <b>additive move is skipped
     * entirely</b> once an override is in the combination, rather than being added on top of it. So
     * a wind volume does not nudge a body that is being knocked back — the shove is the answer, not
     * a starting point. An override, conversely, discards whatever the additives had accumulated.
     * Between the two the result does not depend on the order two unrelated systems queued their
     * moves in.
     *
     * @param activeMove the move that proposed it, for its priority and age
     * @param moveStep   what it proposed; {@link ProposedMove#mixMode} is how it wants to be mixed,
     *                   which the move may have changed from its own {@code mixMode} this tick
     * @param cumulative the combination so far; its {@code mixMode} starts additive, as Unreal's does
     */
    public void mixLayeredMove(LayeredMove activeMove, ProposedMove moveStep,
                               ProposedMove cumulative) {
        // ⚠️⚠️ Direction intent has its OWN rule, which is not the mix mode's — Unreal takes it
        // whenever the move has some, the combination is not a full override, and this move is at
        // least as important as the best so far. So a move that merely adds velocity can still say
        // which way the body is trying to go: it is about the character's decision, not about the
        // arithmetic.
        if (moveStep.hasDirectionIntent && cumulative.mixMode != MoveMixMode.OVERRIDE_ALL
                && activeMove.priority >= currentHighestPriority) {
            cumulative.directionIntent.set(moveStep.directionIntent);
            cumulative.hasDirectionIntent = true;
        }
        MoveMixMode mode = moveStep.mixMode;
        if (mode == MoveMixMode.ADDITIVE_VELOCITY) {
            // ⚠️⚠️⚠️ ONLY the two full overrides block an additive layer, which is Unreal's gate
            // verbatim: `MixMode != OverrideVelocity && MixMode != OverrideAll`. Asking
            // `overridesVelocity()` instead swept in OVERRIDE_EXCEPT_VERTICAL_VELOCITY too — the mix
            // mode a montage's root motion is handed down to in a fall and while it blends out — and
            // a knockback, wind or conveyor landed on nothing there either. Under a montage's own
            // OVERRIDE_ALL it is blocked, as in Unreal.
            if (cumulative.mixMode == MoveMixMode.OVERRIDE_VELOCITY
                    || cumulative.mixMode == MoveMixMode.OVERRIDE_ALL) {
                return;   // skipped, not layered on top — see above
            }
            cumulative.velocity.add(moveStep.velocity);
            if (moveStep.hasAngularVelocity) {
                cumulative.angularYaw += moveStep.angularYaw;
                cumulative.angularPitch += moveStep.angularPitch;
                cumulative.angularRoll += moveStep.angularRoll;
                cumulative.hasAngularVelocity = true;
                // ⚠️ Carried, because it decides what mixProposedMoves does with the result
                // (allowTurnDuringRootMotion). Dropped here, the flag works in a unit test of the
                // mixer and never once fires in a world.
                if (moveStep.angularIsRootMotion) {
                    cumulative.angularIsRootMotion = true;
                    cumulative.rootMotionTurn = moveStep.rootMotionTurn;   // and the play's say in it
                }
            }
            if (moveStep.requestedMode != null) {
                cumulative.requestMode(moveStep.requestedMode, moveStep.remainingDt);
            }
            return;
        }

        if (!checkPriority(activeMove)) {
            return;
        }
        MoveMixMode was = cumulative.mixMode;
        cumulative.mixMode = mode;
        cumulative.velocity.set(moveStep.velocity);
        // ⚠️⚠️⚠️ EVERY override takes the turn, not only OVERRIDE_ALL: Unreal's OverrideVelocity
        // is documented as "Velocity (linear AND angular)" and all of its branches assign it.
        // Gated on OVERRIDE_ALL, an author who picked "Override Velocity" on a movement graph and
        // wired up Angular Yaw had the turn silently dropped.
        // ⚠️ But only a move that HAS a turn overrides one — see the class note.
        if (moveStep.hasAngularVelocity) {
            cumulative.angularYaw = moveStep.angularYaw;
            cumulative.angularPitch = moveStep.angularPitch;
            cumulative.angularRoll = moveStep.angularRoll;
            cumulative.hasAngularVelocity = true;
            // ⚠️ Assigned, not or-ed: the turn that survives is this move's, so where it came
            // from is this move's answer too. An override by a graph-authored move after a
            // montage's must not inherit "this came out of a clip".
            cumulative.angularIsRootMotion = moveStep.angularIsRootMotion;
            cumulative.rootMotionTurn = moveStep.rootMotionTurn;
        }
        if (mode == MoveMixMode.OVERRIDE_VELOCITY) {
            // Unreal's: the move's preferred mode if it has one, and not over an OverrideAll's
            // (MovementMixer.cpp:44-47)
            if (moveStep.requestedMode != null && was != MoveMixMode.OVERRIDE_ALL) {
                cumulative.requestMode(moveStep.requestedMode, moveStep.remainingDt);
            }
        } else {
            // ⚠️ The two whole-proposal overrides copy the move's step (:66, :79), so its preferred
            // mode — or its lack of one — replaces an earlier move's. Kept when this had none, an
            // additive jump's air mode outlived the dash that overrode everything it proposed.
            cumulative.requestMode(moveStep.requestedMode, moveStep.remainingDt);
        }
    }

    /**
     * <b>Folds the layered moves' combination into what the mode proposed</b> — Unreal's
     * {@code MixProposedMoves} ({@code MovementMixer.cpp:182-218}).
     *
     * <p><b>Velocity and displacement together, always.</b> The mode sweeps {@link ProposedMove#delta}
     * and then assigns {@link ProposedMove#velocity} to the state, so adjusting one and not the
     * other gives a body that moves by one number and reports the other — a knockback that displaces
     * nothing while the animation graph blends a hit reaction.
     *
     * <p>An override discards the mode's displacement entirely rather than adding to it, which also
     * discards whatever projection the mode applied — a walk flattens its delta onto the floor
     * plane, and a knockback that kept that flattening could not send a body up a slope.
     *
     * @param moveToMix  the layered moves' combination
     * @param up         which way is up, for the component an {@code OVERRIDE_EXCEPT_VERTICAL}
     *                   leaves alone — Unreal's {@code UpDirection}
     * @param dt         the slice's length, which the displacement is rebuilt from
     * @param cumulative the mode's proposal, mixed into
     */
    public void mixProposedMoves(ProposedMove moveToMix, Vector3fc up, float dt,
                                 SharedSettings settings, ProposedMove cumulative) {
        MoveMixMode mix = moveToMix.mixMode;
        if (mix.overridesVelocity()) {
            if (mix.keepsVerticalVelocity()) {
                // Unreal's projection onto the up direction, term for term: the incoming move's
                // along-plane part plus the existing vertical part. Without it a montage carrying a
                // body horizontally also deletes the gravity the mode just computed, and a character
                // rolling off a ledge floats until the montage ends.
                //
                // ⚠️ Subtract-then-add, in that order: for an axis-aligned up it is EXACT (the
                // incoming vertical minus itself is exactly zero, plus the existing is exactly it),
                // where adding the difference would round the kept vertical by an ulp — a gravity
                // that no longer matches the mode's own, on every tick of every montage.
                float existing = cumulative.velocity.dot(up);
                float incoming = moveToMix.velocity.dot(up);
                cumulative.velocity.set(moveToMix.velocity)
                        .sub(up.x() * incoming, up.y() * incoming, up.z() * incoming)
                        .add(up.x() * existing, up.y() * existing, up.z() * existing);
            } else {
                cumulative.velocity.set(moveToMix.velocity);
            }
            cumulative.delta.set(cumulative.velocity).mul(dt);
        } else {
            cumulative.velocity.add(moveToMix.velocity);
            cumulative.delta.add(moveToMix.velocity.x * dt, moveToMix.velocity.y * dt,
                    moveToMix.velocity.z * dt);
        }
        // ⚠️⚠️⚠️ The turn follows the SAME rule as the velocity, which is Unreal's in all its
        // branches: additive adds it, every override takes it. Only when the layers actually
        // proposed one (see the class note): a knockback proposes a velocity and has no opinion
        // about facing, and erasing the mode's turn with its zero would be "hold right, roll, and
        // the body snaps back" from a different direction.
        // ⭐⭐⭐ ...unless the body may keep being turned while an animation carries it —
        // UCharacterMovementComponent's bAllowPhysicsRotationDuringAnimRootMotion, default off. On,
        // the two compose: the mode's turn happened, and the clip's rotation goes on top of it, as
        // CharacterMovementComponent.cpp:3044-3056 does. ⚠️ Only for a turn that came out of an
        // animation: a graph-authored move that proposed one under an override chose that override.
        // ⭐ And the play the animation came out of may answer for itself (RootMotionTurn): a
        // finisher locked where the character lets the camera steer every other attack.
        if (moveToMix.hasAngularVelocity) {
            CharacterMovementSettings character = settings.characterMovement();
            boolean compose = mix == MoveMixMode.ADDITIVE_VELOCITY
                    || (moveToMix.angularIsRootMotion && moveToMix.rootMotionTurn.allowsModeTurn(character));
            if (compose) {
                cumulative.angularYaw += moveToMix.angularYaw;
                cumulative.angularPitch += moveToMix.angularPitch;
                cumulative.angularRoll += moveToMix.angularRoll;
            } else {
                cumulative.angularYaw = moveToMix.angularYaw;
                cumulative.angularPitch = moveToMix.angularPitch;
                cumulative.angularRoll = moveToMix.angularRoll;
            }
        }
        // ⚠️ Intent is taken only when the layers actually have one — a knockback does not make a
        // body "want" to go anywhere, and overwriting the mode's intent with an empty one would
        // make a character being shoved animate as though it had stopped trying to walk.
        if (moveToMix.hasDirectionIntent) {
            cumulative.directionIntent.set(moveToMix.directionIntent);
            cumulative.hasDirectionIntent = true;
        }
        // ⚠️ The layers' mode request is NOT carried into the mode's proposal: it is a preferred
        // mode, which the solver takes up before the mode is asked and on the move's first slice
        // only. Unreal's MixProposedMoves does copy PreferredMode in its two whole-proposal
        // overrides (MovementMixer.cpp:191-194, 205-213), where nothing reads it afterwards — a
        // mode's own request there is another field, NextModeName. Here the two share one field,
        // so carried, it became the mode's request at the end of every slice for as long as the
        // move ran, and a jump that landed was pulled back into the air on every tick of it.
    }

    /** Clears the round — Unreal's {@code ResetMixerState}, before the layered moves are mixed. */
    public void resetMixerState() {
        currentHighestPriority = Integer.MIN_VALUE;
        currentLongestRunning = Float.NEGATIVE_INFINITY;
    }

    /**
     * Whether this overriding move beats the overriding move that has won the round so far —
     * Unreal's {@code CheckPriority}, term for term: a strictly higher priority takes it outright,
     * and an equal priority takes it only by having started earlier.
     *
     * <p>⚠️ <b>Unreal compares an absolute {@code StartSimTimeMs}; this compares
     * {@link LayeredMove#elapsed}, which is the same order read backwards</b> — every active move is
     * ticked by the same group every tick, so "has been running longer" and "started earlier" cannot
     * disagree, and the solver has no clock an absolute start time could be read from.
     *
     * <p>The result is <b>independent of the order the moves were queued in</b>, which is the
     * property worth having and the reason both branches update the running answer rather than
     * short-circuiting on the first override seen.
     */
    protected boolean checkPriority(LayeredMove move) {
        if (move.priority > currentHighestPriority) {
            currentHighestPriority = move.priority;
            currentLongestRunning = move.elapsed;
            return true;
        }
        if (move.priority == currentHighestPriority && move.elapsed > currentLongestRunning) {
            currentLongestRunning = move.elapsed;
            return true;
        }
        return false;
    }
}

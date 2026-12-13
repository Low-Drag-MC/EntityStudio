package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import org.joml.Vector3fc;

/**
 * How proposals are combined — Unreal's {@code UMovementMixer}: the layered moves into one another, and their
 * combination into what the mode proposed.
 *
 * <p>An object on the mover rather than rules in the solver, because Unreal makes it one (the mover's
 * {@code MovementMixer} is {@code EditAnywhere}, "typically set at BeginPlay") and because that lets a project change
 * them: a game that wants two overriding moves to blend rather than one to win, or a knockback to survive a dash,
 * subclasses this and hands it to {@code MovementComponent.setMovementMixer}, with no edit here or in the solver.
 *
 * <p>Per mover, and stateful for one round: {@link #resetMixerState} clears the highest priority seen so far before
 * each slice's layered moves are mixed, as Unreal's does.
 *
 * <p>Where this is not Unreal's, said here once:
 * <ul>
 *   <li>A turn is overridden only by a move that has one ({@link ProposedMove#hasAngularVelocity}). Unreal's override
 *       branches assign the angular velocity unconditionally, so a knockback that overrides the velocity also stops
 *       the body turning; here a shove with no opinion about facing leaves the mode's turn alone — see that field for
 *       the report that made it so.</li>
 *   <li>The overrides take the velocity, the turn and the mode request, not the whole proposal (Unreal's
 *       {@code OverrideAll} is {@code OutCumulativeMove = MoveStep}). Of what that copy carries, the mode request is
 *       taken as it takes it (the move's, or none); the direction intent is not: it has its own rule, here and in
 *       Unreal, and the whole-proposal copy is the only place Unreal lets an override erase an intent an earlier,
 *       higher-priority move had set.</li>
 *   <li>Ties go to the move running longer, read off {@code elapsed} rather than a start time — see
 *       {@link #checkPriority}.</li>
 *   <li>{@link #mixProposedMoves} takes the slice's length, because a proposal here carries a displacement as well as
 *       a velocity, and the settings, for {@link CharacterMovementSettings#allowTurnDuringRootMotion} — a rule of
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
     * Folds one layered move's contribution into the running combination — Unreal's {@code MixLayeredMove}.
     *
     * <p>An additive move is skipped entirely once an override is in the combination, not added on top: a wind volume
     * does not nudge a body being knocked back, the shove is the answer. An override, conversely, discards what the
     * additives had accumulated. Between the two, the result does not depend on the order two unrelated systems queued
     * their moves in.
     *
     * @param activeMove the move that proposed it, for its priority and age
     * @param moveStep what it proposed; {@link ProposedMove#mixMode} is how it wants to be mixed, which the move may
     *     have changed from its own {@code mixMode} this tick
     * @param cumulative the combination so far; its {@code mixMode} starts additive, as Unreal's does
     */
    public void mixLayeredMove(LayeredMove activeMove, ProposedMove moveStep, ProposedMove cumulative) {
        // Direction intent has its own rule, not the mix mode's: Unreal takes it whenever the move has some, the
        // combination is not a full override, and this move is at least as important as the best so far. So a move
        // that only adds velocity can still say which way the body is trying to go.
        if (moveStep.hasDirectionIntent
                && cumulative.mixMode != MoveMixMode.OVERRIDE_ALL
                && activeMove.priority >= currentHighestPriority) {
            cumulative.directionIntent.set(moveStep.directionIntent);
            cumulative.hasDirectionIntent = true;
        }
        MoveMixMode mode = moveStep.mixMode;
        if (mode == MoveMixMode.ADDITIVE_VELOCITY) {
            // Only the two full overrides block an additive layer, Unreal's gate verbatim:
            // `MixMode != OverrideVelocity && MixMode != OverrideAll`. Asking `overridesVelocity()` would sweep in
            // OVERRIDE_EXCEPT_VERTICAL_VELOCITY too — what a montage's root motion is handed down to in a fall and
            // while it blends out — and a knockback, wind or conveyor would land on nothing there. Under a montage's
            // own OVERRIDE_ALL it is blocked, as in Unreal.
            if (cumulative.mixMode == MoveMixMode.OVERRIDE_VELOCITY || cumulative.mixMode == MoveMixMode.OVERRIDE_ALL) {
                return; // skipped, not layered on top — see above
            }
            cumulative.velocity.add(moveStep.velocity);
            if (moveStep.hasAngularVelocity) {
                cumulative.angularYaw += moveStep.angularYaw;
                cumulative.angularPitch += moveStep.angularPitch;
                cumulative.angularRoll += moveStep.angularRoll;
                cumulative.hasAngularVelocity = true;
                // Carried, because it decides what mixProposedMoves does with the result
                // (allowTurnDuringRootMotion); dropped here, the setting would never take effect in a world.
                if (moveStep.angularIsRootMotion) {
                    cumulative.angularIsRootMotion = true;
                    cumulative.rootMotionTurn = moveStep.rootMotionTurn; // and the play's say in it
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
        // Every override takes the turn, not only OVERRIDE_ALL: Unreal's OverrideVelocity is documented as "Velocity
        // (linear AND angular)" and all its branches assign it. Gated on OVERRIDE_ALL, a movement graph's "Override
        // Velocity" with Angular Yaw wired had the turn silently dropped. But only a move that has a turn overrides
        // one — see the class note.
        if (moveStep.hasAngularVelocity) {
            cumulative.angularYaw = moveStep.angularYaw;
            cumulative.angularPitch = moveStep.angularPitch;
            cumulative.angularRoll = moveStep.angularRoll;
            cumulative.hasAngularVelocity = true;
            // Assigned, not or-ed: the turn that survives is this move's, so where it came from is too. A
            // graph-authored override after a montage's must not inherit "this came out of a clip".
            cumulative.angularIsRootMotion = moveStep.angularIsRootMotion;
            cumulative.rootMotionTurn = moveStep.rootMotionTurn;
        }
        if (mode == MoveMixMode.OVERRIDE_VELOCITY) {
            // Unreal's: the move's preferred mode if it has one, and not over an OverrideAll's
            if (moveStep.requestedMode != null && was != MoveMixMode.OVERRIDE_ALL) {
                cumulative.requestMode(moveStep.requestedMode, moveStep.remainingDt);
            }
        } else {
            // The two whole-proposal overrides copy the move's step in Unreal, so its preferred mode, or its lack of
            // one, replaces an earlier move's. Kept when this had none, an additive jump's air mode outlived the dash
            // that overrode everything it proposed.
            cumulative.requestMode(moveStep.requestedMode, moveStep.remainingDt);
        }
    }

    /**
     * Folds the layered moves' combination into what the mode proposed — Unreal's {@code MixProposedMoves}.
     *
     * <p>Velocity and displacement together, always. The mode sweeps {@link ProposedMove#delta} and then assigns
     * {@link ProposedMove#velocity} to the state, so adjusting one and not the other gives a body that moves by one
     * number and reports the other: a knockback that displaces nothing while the animation graph blends a hit reaction.
     *
     * <p>An override discards the mode's displacement rather than adding to it, and with it whatever projection the
     * mode applied: a walk flattens its delta onto the floor plane, and a knockback that kept that could not send a
     * body up a slope.
     *
     * @param moveToMix the layered moves' combination
     * @param up which way is up, for the component an {@code OVERRIDE_EXCEPT_VERTICAL} leaves alone — Unreal's
     *     {@code UpDirection}
     * @param dt the slice's length, which the displacement is rebuilt from
     * @param cumulative the mode's proposal, mixed into
     */
    public void mixProposedMoves(
            ProposedMove moveToMix, Vector3fc up, float dt, SharedSettings settings, ProposedMove cumulative) {
        MoveMixMode mix = moveToMix.mixMode;
        if (mix.overridesVelocity()) {
            if (mix.keepsVerticalVelocity()) {
                // Unreal's projection onto the up direction, term for term: the incoming move's along-plane part plus
                // the existing vertical part. Without it a montage carrying a body horizontally also deletes the
                // gravity the mode just computed, and a character rolling off a ledge floats until the montage ends.
                //
                // Subtract, then add: for an axis-aligned up that is exact, where adding the difference would round
                // the kept vertical by an ulp, a gravity no longer matching the mode's own on every montage tick.
                float existing = cumulative.velocity.dot(up);
                float incoming = moveToMix.velocity.dot(up);
                cumulative
                        .velocity
                        .set(moveToMix.velocity)
                        .sub(up.x() * incoming, up.y() * incoming, up.z() * incoming)
                        .add(up.x() * existing, up.y() * existing, up.z() * existing);
            } else {
                cumulative.velocity.set(moveToMix.velocity);
            }
            cumulative.delta.set(cumulative.velocity).mul(dt);
        } else {
            cumulative.velocity.add(moveToMix.velocity);
            cumulative.delta.add(moveToMix.velocity.x * dt, moveToMix.velocity.y * dt, moveToMix.velocity.z * dt);
        }
        // The turn follows the same rule as the velocity, Unreal's in all its branches: additive adds it, every
        // override takes it. Only when the layers proposed one (see the class note): a knockback has no opinion about
        // facing, and erasing the mode's turn with its zero would snap the body back.
        // Unless the body may keep being turned while an animation carries it — UCharacterMovementComponent's
        // bAllowPhysicsRotationDuringAnimRootMotion, default off. On, the two compose: the mode's turn happened and the
        // clip's rotation goes on top, as UCharacterMovementComponent does. Only for a turn that came out of an
        // animation: a graph-authored move that proposed one under an override chose that override. And the play the
        // animation came out of may answer for itself (RootMotionTurn): a finisher locked where the character lets the
        // camera steer every other attack.
        if (moveToMix.hasAngularVelocity) {
            if (composesTurn(moveToMix, settings)) {
                cumulative.angularYaw += moveToMix.angularYaw;
                cumulative.angularPitch += moveToMix.angularPitch;
                cumulative.angularRoll += moveToMix.angularRoll;
            } else {
                cumulative.angularYaw = moveToMix.angularYaw;
                cumulative.angularPitch = moveToMix.angularPitch;
                cumulative.angularRoll = moveToMix.angularRoll;
            }
        }
        // Intent is taken only when the layers have one: a knockback does not make a body want to go anywhere, and
        // an empty intent over the mode's would animate a shoved character as though it had stopped trying to walk.
        if (moveToMix.hasDirectionIntent) {
            cumulative.directionIntent.set(moveToMix.directionIntent);
            cumulative.hasDirectionIntent = true;
        }
        // The layers' mode request is not carried into the mode's proposal: it is a preferred mode, which the solver
        // takes up before the mode is asked and on the move's first slice only. Unreal's MixProposedMoves does copy
        // PreferredMode in its two whole-proposal overrides, where nothing reads it afterwards (a mode's own request
        // there is another field, NextModeName). Here the two share one field, so carried, it became the mode's
        // request at the end of every slice while the move ran, and a jump that landed was pulled back into the air.
    }

    /**
     * Whether the layers' turn goes on top of the mode's rather than in its place ({@link #mixProposedMoves}). Asked
     * also where the mode's turn is not in the proposal: a body vanilla moves turns by vanilla's own rules, which a turn
     * in their place holds back ({@code VanillaLayeredMoves}).
     */
    public boolean composesTurn(ProposedMove moveToMix, SharedSettings settings) {
        return moveToMix.mixMode == MoveMixMode.ADDITIVE_VELOCITY
                || (moveToMix.angularIsRootMotion
                        && moveToMix.rootMotionTurn.allowsModeTurn(settings.characterMovement()));
    }

    /** Clears the round — Unreal's {@code ResetMixerState}, before the layered moves are mixed. */
    public void resetMixerState() {
        currentHighestPriority = Integer.MIN_VALUE;
        currentLongestRunning = Float.NEGATIVE_INFINITY;
    }

    /**
     * Whether this overriding move beats the one that has won the round so far — Unreal's {@code CheckPriority}, term
     * for term: a strictly higher priority takes it outright, an equal priority only by having started earlier.
     *
     * <p>Unreal compares an absolute {@code StartSimTimeMs}; this compares {@link LayeredMove#elapsed}, the same order
     * read backwards: every active move is ticked by the same group every tick, so "running longer" and "started
     * earlier" cannot disagree, and the solver has no clock to read an absolute start time from.
     *
     * <p>The result does not depend on the order the moves were queued in, which is why both branches update the
     * running answer rather than short-circuiting on the first override seen.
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

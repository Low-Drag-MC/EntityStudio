package com.lowdragmc.entitystudio.core.movement.modes;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.CommonBlackboard;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveInputType;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.transitions.LeaveFlightTransition;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.FlightSettings;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

import java.util.List;

/**
 * Free flight with gravity switched off — <b>creative mode</b>, and anything else that flies the
 * same way.
 *
 * <p><b>Nothing here decides that the body is flying</b> — {@code CharacterMoveBlock.flying} does,
 * flipped by the {@code TOGGLE_FLY} request an author bound an action to. What this class decides is
 * when flight <i>ends</i>: on touchdown, as vanilla's does, and when the game mode stops permitting
 * it.
 *
 * <p>⚠️ <b>That used to be vanilla's decision and is not any more.</b> The double tap in
 * {@code LocalPlayer.aiStep} is switched off for a driven player and {@code Abilities.flying} is
 * written <i>from</i> our state, so the vanilla systems that read it (fall damage, swimming, the
 * flying speed) still agree with us — but a prefab that binds no toggle simply cannot fly, which is
 * what "an empty mover does nothing" has to mean.
 *
 * <p>Getting in is {@link com.lowdragmc.entitystudio.core.movement.transitions.EnterFlightTransition},
 * placed on the other modes ({@code MovementModes.character}). Getting out is this mode's own rule,
 * {@link LeaveFlightTransition}, which it brings: the same two questions, asked before every move.
 *
 * <h2>The numbers</h2>
 *
 * <p>Vanilla's flight is two exponential approaches with different rates, and so is this. Horizontal
 * is {@code moveRelative(abilities.getFlyingSpeed())} against the 0.91 air friction, whose fixed
 * point is {@code 0.05 × 0.91 / (1 − 0.91)} ≈ 0.5 per tick — the 10.9 blocks/s a creative player
 * knows, doubled while sprinting because {@code Player.getFlyingSpeed} doubles the input. Vertical
 * is {@code Player.travel}'s own line, {@code setDeltaMovement(x, previousY × 0.6, z)}, fed by
 * {@code aiStep}'s {@code ±flyingSpeed × 3}: fixed point 0.375 per tick, or 7.5 blocks/s.
 *
 * <p>They are expressed as a target speed and a drag rather than as an impulse and a friction
 * because that is the model {@code SwimmingMode} already uses, and because it keeps the authored
 * numbers meaning what they say: {@link #flySpeed} is the speed a body flies at, not an acceleration
 * whose fixed point somebody has to work out.
 */
public class FlyingMode implements MovementMode {

    /** It stands on floors and counts jumps — see {@link CharacterMoveBlock}. */
    @Override
    public List<MoveStateBlockType<?>> stateBlocks() {
        return List.of(CharacterMoveBlock.TYPE);
    }

    /** The push, and Jump / Descend for up and down. */
    @Override
    public List<MoveIntentBlockType<?>> inputBlocks() {
        return List.of(CharacterIntentBlock.TYPE);
    }

    /**
     * ⭐ Its own speeds are <b>settings</b> now, for the reason {@link SwimmingSettings} gives: a
     * number on a mode is a number no modifier can reach.
     */
    @Override
    public List<MovementSettingsType<?>> sharedSettingsClasses() {
        return List.of(CharacterMovementSettings.TYPE, FlightSettings.TYPE);
    }

    @Override
    public String id() {
        return MovementModes.FLYING;
    }

    /** Leave to fly, asked before this mode moves — see {@link LeaveFlightTransition}. */
    @Override
    public List<MoveTransition> transitions() {
        return List.of(new LeaveFlightTransition());
    }

    /** Unreal's flying carries {@code Mover.IsInAir} and {@code Mover.IsFlying} ({@code FlyingMode.cpp:19-20}). */
    @Configurable(name = "es.movement.mode.gameplay_tags", tips = "es.movement.mode.gameplay_tags.tips")
    public GameplayTagContainer gameplayTags = new GameplayTagContainer(List.of(
            MoverTags.IS_IN_AIR, MoverTags.IS_FLYING));

    @Override
    public GameplayTagContainer gameplayTags() {
        return gameplayTags;
    }

    @Override
    public float maxSpeed(MoveState state, SharedSettings settings) {
        FlightSettings flight = settings.get(FlightSettings.TYPE);
        return flight == null ? 0f : flight.flySpeed * flight.sprintMultiplier;
    }

    /** Vanilla's {@code resetFallDistance()}, one line below the vertical damping in {@code travel}. */
    @Override
    public boolean clearsFallDistance(MoveState state) {
        return true;
    }

    /** Taking off ends the time spent falling — the same reason entering water does. */
    @Override
    public void onEnter(MoveState state, String from, MoveEnv env) {
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        if (legs != null) {
            legs.airTicks = 0;
            legs.grounded = false;
        }
    }

    @Override
    public void generateMove(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings,
                             ProposedMove out) {
        // The stance, not the key — the same source WalkingMode scales by, so "sprinting" means one
        // thing to the speed, to the watcher across the map and to the animation graph.
        FlightSettings flight = settings.get(FlightSettings.TYPE);
        if (flight == null) {
            return;   // declared and not there: nothing says how this body flies
        }
        CharacterMoveBlock stance = state.block(CharacterMoveBlock.TYPE);
        float speed = flight.flySpeed * (stance.sprinting ? flight.sprintMultiplier : 1f)
                * env.blockSpeedFactor;

        // out.delta is scratch until the last line — see WalkingMode.generateMove. The horizontal
        // target: a direction times the speed, or a velocity capped at it.
        float targetY = 0f;
        boolean asked = input.moveInputType == MoveInputType.VELOCITY;
        if (asked) {
            // ⚠️ The vertical is the velocity's own rather than read off JUMP and DESCEND: a producer
            // that asks for a velocity has said which way is up — and which way along, so a velocity
            // over the speed or the climb rate is slowed whole to fit both, never bent off its line
            // by capping the two apart (doc 59 §9.4: a path flown up a slope climbed first and left it)
            float along = (float) Math.sqrt(input.intent.x * input.intent.x + input.intent.z * input.intent.z);
            float fit = 1f;
            if (along > speed) {
                fit = speed / along;
            }
            if (Math.abs(input.intent.y) * fit > flight.verticalSpeed) {
                fit = flight.verticalSpeed / Math.abs(input.intent.y);
            }
            float scale = speed > 0f ? fit / speed : 0f;
            out.delta.set(input.intent.x * scale, 0f, input.intent.z * scale);
            targetY = input.intent.y * fit;
        } else {
            MovementUtils.clampIntent(input.intent, out.delta);
            // JUMP and DESCEND rather than JUMP and SNEAK, exactly as swimming reads them: a flying
            // body is not crouching, and vanilla agrees — LocalPlayer.aiStep counts shift as −1 on
            // the flight axis while Player.updatePlayerPose refuses to crouch a flying player at all.
            if (input.has(MoveFlags.JUMP)) {
                targetY = flight.verticalSpeed;
            } else if (input.has(MoveFlags.DESCEND)) {
                targetY = -flight.verticalSpeed;
            }
        }
        // the body's decision, for the replicated state, up and down included — Unreal's flying mode proposes the
        // whole input as its intent (AirMovementUtils.cpp:18-19)
        MovementUtils.proposeIntent(out.directionIntent.set(out.delta.x,
                flight.verticalSpeed > 0f ? targetY / flight.verticalSpeed : 0f, out.delta.z), out);
        float targetX = out.delta.x * speed;
        float targetZ = out.delta.z * speed;

        out.velocity.set(state.velocity);
        // ⚠️ "Accelerate to it" is the drag here — flight has no acceleration of its own — so a
        // velocity input taken outright skips the pull, the same choice Unreal's FlyingMode makes
        // through bUseAccelerationForVelocityMove (FlyingMode.cpp:68).
        CharacterMovementSettings character = settings.characterMovement();
        boolean accelerate = character == null || character.useAccelerationForVelocityMove;
        if (MovementUtils.takesVelocityOutright(input, state.velocity.length(),
                (float) Math.sqrt(targetX * targetX + targetY * targetY + targetZ * targetZ),
                accelerate)) {
            out.velocity.set(targetX, targetY, targetZ);
        } else {
            float pull = Math.min(1f, flight.drag * input.dt);
            // a velocity asked for is closed in on along its line: one pull every way, or the quicker one bends it
            float verticalPull = asked ? pull : Math.min(1f, flight.verticalDrag * input.dt);
            out.velocity.x += (targetX - out.velocity.x) * pull;
            out.velocity.z += (targetZ - out.velocity.z) * pull;
            out.velocity.y += (targetY - out.velocity.y) * verticalPull;
        }

        out.delta.set(out.velocity).mul(input.dt);
    }

    @Override
    public void simulate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings,
                         ProposedMove proposed, MoveExecutor executor,
                         MoveExecutor.SweepResult scratch) {
        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);
        // "flying = no valid floor" — Unreal's flying, in those words (FlyingMode.cpp:98)
        env.blackboard.invalidate(CommonBlackboard.LAST_FLOOR_RESULT);

        scratch.reset();
        executor.sweep(proposed.delta, scratch);
        state.velocity.set(proposed.velocity);

        if (scratch.horizontalCollision) {
            MovementUtils.adoptSweptVelocity(state.velocity, scratch.moved, input.dt);
        }
        MovementUtils.stopAtCeiling(state.velocity, scratch.verticalCollision);

        // Resting on a floor while flying is an ordinary thing to do — vanilla lets you land and
        // stand there until aiStep notices and turns the ability off a tick later. Reporting the
        // contact is what stops an animation graph blending a hover over planted feet.
        if (scratch.onGround) {
            legs.land(1f);
            if (state.velocity.y < 0f) {
                state.velocity.y = 0f;
            }
        } else {
            legs.grounded = false;
            legs.groundNormal.zero();
        }
        legs.airTicks = 0;

        // Touching down ends the flight, as vanilla's does (LocalPlayer.aiStep clears
        // Abilities.flying on the ground). Cleared HERE rather than by that line, because the state
        // is ours now and this is the half of the tick a rollback replays.
        if (scratch.onGround) {
            legs.flying = false;
        }
        // …or the toggle went off, or the game mode stopped allowing it at all — which
        // LeaveFlightTransition asks before the move, and asked again here for the slice a rule
        // is not asked in. ⚠️ Not of a body the simulation put here (MoveState.modeRequested):
        // that flight is Unreal's, which nothing but another mode ends — touching down included,
        // or a montage that rises out of a dip would lose its height on the floor of it.
        if (!state.modeRequested && (!env.mayFly || !legs.flying)) {
            legs.flying = false;
            proposed.requestMode(settings.groundOrAirMode(scratch.onGround), 0f);
        }
    }
}

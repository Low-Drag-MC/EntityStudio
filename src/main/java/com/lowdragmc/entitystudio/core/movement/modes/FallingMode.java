package com.lowdragmc.entitystudio.core.movement.modes;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.CommonBlackboard;
import com.lowdragmc.entitystudio.core.movement.FloorCheckResult;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlockType;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.FallingSettings;
import com.lowdragmc.entitystudio.core.movement.settings.StanceSettings;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.List;

/**
 * Airborne, under gravity, steering as much as its air control allows. Its numbers are {@link FallingSettings}.
 *
 * <p>Deviates from Unreal, which keeps {@code AirControlPercentage} and {@code TerminalVerticalSpeed} on
 * {@code UFallingMode}: ours are in a bundle so a modifier can reach them, as a modifier changes settings and nothing
 * else.
 */
public class FallingMode implements MovementMode {

    /**
     * How hard levitation pulls the body toward its target speed, per second: vanilla's {@code 0.2} per tick, from
     * {@code LivingEntity.travel}'s levitation branch. Not authored: it transcribes vanilla's number, and an author
     * wanting a different feel has {@link MoveEnv#levitationSpeed}; another approach rate would only make our potion
     * behave unlike everybody else's.
     */
    private static final float LEVITATION_PULL = 4f;

    /** It lands on floors — see {@link CharacterMoveBlock}. */
    @Override
    public List<MoveStateBlockType<?>> stateBlocks() {
        return List.of(CharacterMoveBlock.TYPE);
    }

    /** Air control, the facing and the stance buttons. */
    @Override
    public List<MoveIntentBlockType<?>> inputBlocks() {
        return List.of(CharacterIntentBlock.TYPE);
    }

    /**
     * Unreal's falling declares the first; the second holds what Unreal keeps on the mode (class note); the third is
     * the stance, which steers in the air as on the ground ({@link #generateMove}).
     */
    @Override
    public List<MovementSettingsType<?>> sharedSettingsClasses() {
        return List.of(CharacterMovementSettings.TYPE, FallingSettings.TYPE, StanceSettings.TYPE);
    }

    @Override
    public String id() {
        return MovementModes.FALLING;
    }

    /**
     * Unreal's falling carries {@code Mover.IsInAir}, {@code Mover.IsFalling} and
     * {@code Mover.SkipVerticalAnimRootMotion}, the last so root motion that overrides everything leaves gravity
     * working.
     */
    @Configurable(name = "es.movement.mode.gameplay_tags", tips = "es.movement.mode.gameplay_tags.tips")
    public GameplayTagContainer gameplayTags = new GameplayTagContainer(
            List.of(MoverTags.IS_IN_AIR, MoverTags.IS_FALLING, MoverTags.SKIP_VERTICAL_ANIM_ROOT_MOTION));

    @Override
    public GameplayTagContainer gameplayTags() {
        return gameplayTags;
    }

    /** The speed it steers toward, as walking's is, so the two cannot disagree — see {@link WalkingMode#maxSpeed}. */
    @Override
    public float maxSpeed(MoveState state, SharedSettings settings) {
        CharacterMovementSettings character = settings.characterMovement();
        return character == null ? 0f : character.maxSpeed * MovementUtils.stanceMultiplier(state, settings);
    }

    @Override
    public void generateMove(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
        out.velocity.set(state.velocity);

        // Air control is a fraction of ground acceleration, and braking in the air the same fraction: at full ground
        // braking a mover would stop dead mid-jump, as if hitting an invisible wall. Toward the ceiling walking steers
        // toward, stance and attribute included: toward the walk, a sprint jump slowed to walking pace mid-air, where
        // vanilla keeps the sprint, and a body under Swiftness decelerated the moment it left the ground.
        CharacterMovementSettings character = settings.characterMovement();
        FallingSettings air = settings.get(FallingSettings.TYPE);
        if (character == null || air == null) {
            return; // declared and not there: nothing shared says how this steers and falls
        }
        float speed = character.maxSpeed
                * MovementUtils.stanceMultiplier(state, settings)
                * env.blockSpeedFactor
                * Math.max(0f, env.speedFactor);
        // out.delta is scratch until the last line — see WalkingMode.generateMove
        MovementUtils.directionIntent(input, speed, out.delta);
        // the body's decision, for the replicated state: Unreal's air modes propose one as walking does, so a body
        // jumping forward is still trying to go forward
        MovementUtils.proposeIntent(out.delta, out);
        out.delta.set(out.delta.x * speed, 0f, out.delta.z * speed); // now the target velocity
        // A velocity input is taken outright in the air as on the ground: Unreal's FallingMode passes the same
        // bUseAccelerationForVelocityMove to the same ComputeVelocity. Not scaled by air control: the input already
        // said what velocity.
        if (MovementUtils.takesVelocityOutright(
                input,
                state.horizontalSpeed(),
                (float) Math.hypot(out.delta.x, out.delta.z),
                character.useAccelerationForVelocityMove)) {
            out.velocity.x = out.delta.x;
            out.velocity.z = out.delta.z;
        } else {
            MovementUtils.accelerateHorizontal(
                    out.velocity,
                    out.delta,
                    character.acceleration * air.airControl,
                    character.deceleration * air.airControl,
                    character.stopThreshold,
                    input.dt);
        }

        // No jump here, as there is none in Unreal's FallingMode: an air jump is MultiJumpMove's.
        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);
        if (legs.grounded && out.velocity.y > 0f) {
            // The take-off tick. A body that begins the tick on the ground with upward speed (a jump, a launch)
            // leaves with all of it, and gravity pulls from the next tick: vanilla's order (jumpFromGround sets the
            // speed, travel moves by it, then comes the 0.08). Deviates from Unreal, which takes the tick's gravity
            // off first: at twenty ticks a second the same take-off speed would rise a third of a block less and not
            // clear the block a vanilla jump clears. It is why 8.4 is still vanilla's 0.42 a tick.
        } else if (env.levitating) {
            // Levitation replaces gravity rather than fighting it (vanilla's is an `else if` on the same chain), so a
            // levitating body neither falls nor accelerates past the effect's speed. Approached rather than assigned,
            // so stepping into the effect at terminal velocity slows over a moment instead of reversing in one tick.
            out.velocity.y += (env.levitationSpeed - out.velocity.y) * Math.min(1f, LEVITATION_PULL * input.dt);
        } else {
            // gravityFor, not gravity: slow falling is a cap that applies only on the way down, and asking here gives
            // every mode the effect without knowing it exists
            out.velocity.y -= env.gravityFor(out.velocity.y) * input.dt;
            if (out.velocity.y < -air.terminalVelocity) {
                out.velocity.y = -air.terminalVelocity;
            }
        }

        out.delta.set(out.velocity).mul(input.dt);
    }

    @Override
    public void simulate(
            MoveState state,
            MoveInput input,
            MoveEnv env,
            SharedSettings settings,
            ProposedMove proposed,
            MoveExecutor executor,
            MoveExecutor.SweepResult scratch) {
        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);

        // "falling = no valid floor", in Unreal's falling's own words
        env.blackboard.invalidate(CommonBlackboard.LAST_FLOOR_RESULT);

        scratch.reset();
        executor.sweep(proposed.delta, scratch);
        state.velocity.set(proposed.velocity);
        legs.airTicks++;

        if (scratch.horizontalCollision) {
            MovementUtils.adoptSweptVelocity(state.velocity, scratch.moved, input.dt);
        }

        if (scratch.onGround && env.tags.heldBySimulation(state, MoverTags.DISABLE_LANDING, false)) {
            // held off the ground mode — ChaosMover's landing check (core Mover declares the tag and never reads it),
            // which asks the simulation's own tags, never ones added from outside (heldBySimulation). Only the landing
            // is held off: the floor still stops the fall and the body is touching it, as a flier resting on a floor
            // is. Left "not grounded", every tick of resting was reported as a landing and a moving floor never
            // carried it.
            legs.land(1f);
            if (state.velocity.y < 0f) {
                state.velocity.y = 0f;
            }
            return;
        }
        if (scratch.onGround) {
            legs.land(1f);
            state.velocity.y = 0f;
            // and the floor it landed on, Unreal's LandingFloor
            env.blackboard
                    .getOrAdd(CommonBlackboard.LAST_FLOOR_RESULT, FloorCheckResult.class, FloorCheckResult::new)
                    .standingOn(legs.groundNormal, state.locationX(), state.locationY(), state.locationZ());
            // land, into the ground mode from the next tick. Nothing is handed on: vanilla's collision spent the whole
            // tick (the fall clipped at the floor, the rest carried on), where Unreal's sweep stops at the hit and
            // hands the ground mode what is left
            proposed.requestMode(settings.groundMode(), 0f);
            return;
        }

        MovementUtils.stopAtCeiling(state.velocity, scratch.verticalCollision);
        legs.grounded = false;
        legs.groundNormal.zero();
    }
}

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
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.List;

/**
 * Airborne, under gravity, with whatever air control this mode allows.
 *
 * <p>Air control and terminal velocity are its own — nothing else reads them. Walk speed is shared
 * ({@link SharedSettings}) because walking reads it too.
 */
public class FallingMode implements MovementMode {

    /** Fraction of {@link SharedSettings#acceleration} usable while airborne. 0 is no air control. */
    @Configurable(name = "es.movement.air_control", tips = "es.movement.air_control.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    protected float airControl = 0.2f;

    /** Terminal downward speed, blocks/s. Vanilla's is about 78. */
    @Configurable(name = "es.movement.terminal_velocity", tips = "es.movement.terminal_velocity.tips")
    @ConfigNumber(
            range = {0, 200},
            wheel = 1)
    protected float terminalVelocity = 78.4f;

    /**
     * How hard levitation pulls the body toward its target speed, per second.
     *
     * <p>Vanilla's {@code 0.2} per tick, from {@code LivingEntity.travel}'s levitation branch. Not
     * authored: it is a transcription of somebody else's number, and an author who wants a different
     * feel has {@link MoveEnv#levitationSpeed} — changing the approach rate would only make our
     * potion behave unlike everybody else's.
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

    /** Unreal's {@code FallingMode.cpp:28} declares exactly this one. */
    @Override
    public List<MovementSettingsType<?>> sharedSettingsClasses() {
        return List.of(CharacterMovementSettings.TYPE);
    }

    @Override
    public String id() {
        return MovementModes.FALLING;
    }

    /**
     * Unreal's falling carries {@code Mover.IsInAir}, {@code Mover.IsFalling} and
     * {@code Mover.SkipVerticalAnimRootMotion} ({@code FallingMode.cpp:30-32}) — the last so root
     * motion that overrides everything leaves gravity working.
     */
    @Configurable(name = "es.movement.mode.gameplay_tags", tips = "es.movement.mode.gameplay_tags.tips")
    public GameplayTagContainer gameplayTags = new GameplayTagContainer(
            List.of(MoverTags.IS_IN_AIR, MoverTags.IS_FALLING, MoverTags.SKIP_VERTICAL_ANIM_ROOT_MOTION));

    @Override
    public GameplayTagContainer gameplayTags() {
        return gameplayTags;
    }

    @Override
    public void generateMove(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
        out.velocity.set(state.velocity);

        // Air control is a fraction of ground acceleration, and braking in the air is the SAME
        // fraction — a mover that decelerated in the air at full ground braking would stop dead
        // mid-jump, which reads as hitting an invisible wall.
        // the same ceiling walking steers toward, attribute and all — otherwise a body under a
        // potion of Swiftness decelerates the moment it leaves the ground
        CharacterMovementSettings character = settings.characterMovement();
        if (character == null) {
            return; // declared and not there: nothing shared says how fast this steers
        }
        float speed = character.maxSpeed * env.blockSpeedFactor * Math.max(0f, env.speedFactor);
        // out.delta is scratch until the last line — see WalkingMode.generateMove
        MovementUtils.directionIntent(input, speed, out.delta);
        // the body's decision, for the replicated state — Unreal's air modes propose one as walking does
        // (AirMovementUtils.cpp:18-19), so a body jumping forward is still trying to go forward
        MovementUtils.proposeIntent(out.delta, out);
        out.delta.set(out.delta.x * speed, 0f, out.delta.z * speed); // now the target velocity
        // ⚠️ A velocity input is taken outright in the air as on the ground — Unreal's FallingMode
        // passes the same bUseAccelerationForVelocityMove to the same ComputeVelocity
        // (FallingMode.cpp:92). Not scaled by air control: the input already said what velocity.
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
                    character.acceleration * airControl,
                    character.deceleration * airControl,
                    character.stopThreshold,
                    input.dt);
        }

        // ⚠️ No jump here, as there is none in Unreal's FallingMode: an air jump is MultiJumpMove's.
        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);
        if (legs.grounded && out.velocity.y > 0f) {
            // ⭐⭐ The take-off tick. A body that begins the tick on the ground with somewhere to go
            // upward — a jump's impulse, a launch — leaves with the whole of that speed, and gravity
            // pulls from the next tick: vanilla's order (jumpFromGround sets the speed, travel moves
            // by it, and only then comes the 0.08). ⚠️ Unreal takes the tick's gravity off first
            // (FallingMode.cpp:119, moved by at :207), and at twenty ticks a second that is not a
            // rounding error: the same take-off speed would rise a third of a block less and not
            // clear the block a vanilla jump clears. This is ours, and it is why 8.4 is still
            // vanilla's 0.42 a tick.
        } else if (env.levitating) {
            // Levitation REPLACES gravity rather than fighting it — vanilla's is an `else if` on the
            // same chain, so a levitating body neither falls nor accelerates past the effect's own
            // speed. Approach rather than assignment, so stepping into the effect at terminal
            // velocity slows down over a moment instead of reversing on one tick.
            out.velocity.y += (env.levitationSpeed - out.velocity.y) * Math.min(1f, LEVITATION_PULL * input.dt);
        } else {
            // gravityFor, not gravity: slow falling is a cap that only applies on the way down, and
            // asking for it here is what gives every mode the effect without knowing it exists
            out.velocity.y -= env.gravityFor(out.velocity.y) * input.dt;
            if (out.velocity.y < -terminalVelocity) {
                out.velocity.y = -terminalVelocity;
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

        // "falling = no valid floor" — Unreal's falling says it in these words (FallingMode.cpp:171)
        env.blackboard.invalidate(CommonBlackboard.LAST_FLOOR_RESULT);

        scratch.reset();
        executor.sweep(proposed.delta, scratch);
        state.velocity.set(proposed.velocity);
        legs.airTicks++;

        if (scratch.horizontalCollision) {
            MovementUtils.adoptSweptVelocity(state.velocity, scratch.moved, input.dt);
        }

        if (scratch.onGround && env.tags.heldBySimulation(state, MoverTags.DISABLE_LANDING, false)) {
            // held off the ground mode — ChaosMover's landing check, which core Mover declares the
            // tag for and never reads (ChaosCharacterLandingCheck.cpp:57), and which asks the
            // simulation's own tags, never the ones added from outside (see heldBySimulation). Only
            // the landing is held off: the floor still stops the fall, and the body is touching it,
            // as a flier resting on a floor is. Left "not grounded", every tick of resting was
            // reported as a landing and a moving floor never carried it.
            legs.land(1f);
            if (state.velocity.y < 0f) {
                state.velocity.y = 0f;
            }
            return;
        }
        if (scratch.onGround) {
            legs.land(1f);
            state.velocity.y = 0f;
            // and the floor it landed on — Unreal's LandingFloor (FallingMode.cpp:239)
            env.blackboard
                    .getOrAdd(CommonBlackboard.LAST_FLOOR_RESULT, FloorCheckResult.class, FloorCheckResult::new)
                    .standingOn(legs.groundNormal, state.locationX(), state.locationY(), state.locationZ());
            // land, into the ground mode from the next tick. Nothing is handed on: vanilla's
            // collision spent the whole tick — the fall clipped at the floor, the rest carried on —
            // where Unreal's sweep stops at the hit and hands the ground mode what is left
            // (FallingMode.cpp:329-343)
            proposed.requestMode(settings.groundMode(), 0f);
            return;
        }

        MovementUtils.stopAtCeiling(state.velocity, scratch.verticalCollision);
        legs.grounded = false;
        legs.groundNormal.zero();
    }
}

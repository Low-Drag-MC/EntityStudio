package com.lowdragmc.entitystudio.core.movement.modes;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.CommonBlackboard;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.transitions.LeaveClimbableTransition;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.List;

/**
 * On a ladder, a vine or a scaffold.
 *
 * <p><b>{@link MoveEnv#climbable} was sampled long before anything read it</b> — the sampler even
 * special-cased scaffolding — and no mode ever asked. A body wearing a mover walked up to a ladder
 * and fell down it, because {@code LivingEntity.travel} (which is where vanilla's whole ladder
 * behaviour lives, in {@code handleOnClimbable}) is exactly the method this project cancels.
 *
 * <h2>Vanilla's rules, and where each one is here</h2>
 *
 * <p>{@code handleOnClimbable} does three things and then {@code handleRelativeFrictionAndCalculate​Movement}
 * does a fourth:
 *
 * <ol>
 *   <li>clamps horizontal speed to ±0.15/tick — {@link #climbSpeed};</li>
 *   <li>clamps descent to −0.15/tick — {@link #slideSpeed}, applied as a floor on the fall so that
 *       gravity still does the accelerating;</li>
 *   <li>holds a <b>crouching</b> body still, unless what it is on is a scaffold — the one place
 *       {@link MoveEnv#scaffolding} matters, and the reason people build with the stuff;</li>
 *   <li>after the move, sets the vertical speed to +0.2/tick whenever the body is <b>pressed into</b>
 *       the climbable or is holding jump — {@link #climbUpSpeed}, in {@link #simulate}.</li>
 * </ol>
 *
 * <p>That last one is why a ladder is climbed at about 2.35 blocks per second rather than at the 4
 * the number suggests: the +0.2 is assigned <i>after</i> the displacement it would have caused, so
 * the tick that actually travels it has already had a tick of gravity taken off. Gravity is applied
 * here for the same reason it is in vanilla's branch — without it, one press against a ladder would
 * launch a body upward for ever, because nothing else ever brings the assignment back down.
 *
 * <p><b>Crouch is read as a stance, not as {@link MoveFlags#DESCEND}.</b> Swimming deliberately does
 * the opposite, and the two are not inconsistent: in water "down" is a direction you can ask to go,
 * and on a ladder vanilla's rule really is about the crouch — {@code isSuppressingSlidingDownLadder()}
 * is literally {@code isShiftKeyDown()}. Reading DESCEND here as well would give one key two
 * contradictory jobs on the same tick.
 */
public class ClimbingMode implements MovementMode {

    /** Horizontal speed while on a climbable, blocks/s. Vanilla clamps to 0.15/tick. */
    @Configurable(name = "es.movement.climb_speed", tips = "es.movement.climb_speed.tips")
    @ConfigNumber(
            range = {0, 20},
            wheel = 0.1)
    protected float climbSpeed = 3f;

    /**
     * Speed assigned on pressing into the climbable or holding jump, blocks/s. Vanilla's 0.2/tick.
     *
     * <p>Not the speed a body actually climbs at — see the class note.
     */
    @Configurable(name = "es.movement.climb_up_speed", tips = "es.movement.climb_up_speed.tips")
    @ConfigNumber(
            range = {0, 20},
            wheel = 0.1)
    protected float climbUpSpeed = 4f;

    /** Fastest a body may slide down, blocks/s. Vanilla's −0.15/tick floor. */
    @Configurable(name = "es.movement.climb_slide_speed", tips = "es.movement.climb_slide_speed.tips")
    @ConfigNumber(
            range = {0, 20},
            wheel = 0.1)
    protected float slideSpeed = 3f;

    /** The speed a press into the climbable, or a held jump, assigns — not the rate it climbs at, which loses gravity. */
    public float climbUpSpeed() {
        return climbUpSpeed;
    }

    /** The fastest a body slides down. */
    public float slideSpeed() {
        return slideSpeed;
    }

    /** It stands on floors and counts jumps — see {@link CharacterMoveBlock}. */
    @Override
    public List<MoveStateBlockType<?>> stateBlocks() {
        return List.of(CharacterMoveBlock.TYPE);
    }

    /** The push, and Jump to climb or let go. */
    @Override
    public List<MoveIntentBlockType<?>> inputBlocks() {
        return List.of(CharacterIntentBlock.TYPE);
    }

    /** It accelerates and brakes like everything else; the climb speeds above are its own. */
    @Override
    public List<MovementSettingsType<?>> sharedSettingsClasses() {
        return List.of(CharacterMovementSettings.TYPE);
    }

    @Override
    public String id() {
        return MovementModes.CLIMBING;
    }

    /** Being in a climbable block, asked before this mode moves — see {@link LeaveClimbableTransition}. */
    @Override
    public List<MoveTransition> transitions() {
        return List.of(new LeaveClimbableTransition());
    }

    /** Ours, as the mode is. */
    @Configurable(name = "es.movement.mode.gameplay_tags", tips = "es.movement.mode.gameplay_tags.tips")
    public GameplayTagContainer gameplayTags = new GameplayTagContainer(List.of(MoverTags.IS_CLIMBING));

    @Override
    public GameplayTagContainer gameplayTags() {
        return gameplayTags;
    }

    @Override
    public float maxSpeed(MoveState state, SharedSettings settings) {
        return climbSpeed;
    }

    /** Vanilla's {@code resetFallDistance()}, the first line of {@code handleOnClimbable}. */
    @Override
    public boolean clearsFallDistance(MoveState state) {
        return true;
    }

    /** Grabbing hold ends the time in the air, exactly as entering water does. */
    @Override
    public void onEnter(MoveState state, String from, MoveEnv env) {
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        if (legs != null) {
            legs.airTicks = 0;
        }
    }

    @Override
    public void generateMove(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
        out.velocity.set(state.velocity);

        // Horizontal is a target rather than vanilla's clamp-what-you-had, which is the model every
        // other mode here uses. The ceiling is the same number; what differs is that stepping onto a
        // ladder at a sprint sheds the excess over a few ticks instead of on one.
        CharacterMovementSettings character = settings.characterMovement();
        if (character == null) {
            return; // declared and not there: nothing shared says how this accelerates
        }
        float speed = climbSpeed * env.blockSpeedFactor;
        // out.delta is scratch until the last line — see WalkingMode.generateMove
        MovementUtils.directionIntent(input, speed, out.delta);
        MovementUtils.proposeIntent(out.delta, out); // the body's decision, as every mode here proposes one
        out.delta.set(out.delta.x * speed, 0f, out.delta.z * speed); // now the target velocity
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
                    character.acceleration,
                    character.deceleration,
                    character.stopThreshold,
                    input.dt);
        }

        // Gravity first, then the ladder's two clamps — vanilla's order, and the reason a climb
        // settles at a speed rather than accelerating away from one.
        out.velocity.y -= env.gravityFor(out.velocity.y) * input.dt;
        if (out.velocity.y < -slideSpeed) {
            out.velocity.y = -slideSpeed;
        }
        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);
        if (out.velocity.y < 0f && legs.crouching && !env.scaffolding) {
            out.velocity.y = 0f; // hold on. On a scaffold the same key lets go, which is the point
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
        // a body on a ladder is held by it, not standing on a floor
        env.blackboard.invalidate(CommonBlackboard.LAST_FLOOR_RESULT);

        scratch.reset();
        executor.sweep(proposed.delta, scratch);
        state.velocity.set(proposed.velocity);

        if (scratch.horizontalCollision) {
            MovementUtils.adoptSweptVelocity(state.velocity, scratch.moved, input.dt);
        }
        MovementUtils.stopAtCeiling(state.velocity, scratch.verticalCollision);

        // Pressed into it, or asking to go up: haul. After the sweep, which is where vanilla puts it
        // and which is what makes the sustained climb rate a tick of gravity slower than this number.
        //
        // ⚠️ No "unless something is in the way vertically" guard, however sensible one sounds.
        // Every climb starts with the body standing on the floor at the foot of the ladder, and
        // standing on a floor IS a vertical collision — the tick before reported one, because the
        // body tried to sink and could not. Guarded, a body walked into a ladder and stayed exactly
        // where it was, for ever, in the correct mode, with no error: the one arrangement no unit
        // test caught because a hand-written world reports a wall without reporting a floor.
        if (scratch.horizontalCollision || input.has(MoveFlags.JUMP)) {
            state.velocity.y = climbUpSpeed;
        }

        // A body on a ladder is never airborne: it has something to push off. Vanilla agrees by a
        // different route — resetFallDistance.
        legs.airTicks = 0;
        if (scratch.onGround) {
            // standing on the floor inside the ladder's own block, which is how every climb starts
            legs.land(1f);
            if (state.velocity.y < 0f) {
                state.velocity.y = 0f;
            }
        } else {
            legs.grounded = false;
            legs.groundNormal.zero();
        }

        // Let go. LeaveClimbableTransition, which this mode brings, asks before the move; asked
        // again here for a body a layered move's preferred mode put here mid-slice, whose rules wait
        // for the next slice.
        if (!env.climbable) {
            proposed.requestMode(settings.airMode(), 0f);
        }
    }
}

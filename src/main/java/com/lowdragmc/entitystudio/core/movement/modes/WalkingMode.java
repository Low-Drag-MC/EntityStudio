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
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.StanceSettings;
import com.lowdragmc.entitystudio.core.movement.transitions.LeaveGroundTransition;
import com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * On the ground and under its own power. Its speeds are shared settings ({@link #sharedSettingsClasses}), not fields
 * of its own. Subclassable — see {@link MovementMode}.
 */
public class WalkingMode implements MovementMode {

    /**
     * "Optional modular object for generating rotation towards the desired orientation. If not specified, linear
     * interpolation will be used." — Unreal's {@code UWalkingMode::TurnGenerator}, in its own words.
     *
     * <p>On this mode rather than on {@link MovementMode}, because that is where Unreal puts it: {@code UWalkingMode},
     * {@code UNavWalkingMode} and their async twins each carry one; falling, flying and swimming carry none. A mode
     * that wants one declares one. Reached through {@link #turnGenerator()} and {@link #setTurnGenerator}; null is the
     * default rule.
     *
     * <p>{@code @Persisted} and not {@code @Configurable}, though an author chooses it.
     * {@code MovementModeContractTest} asks a mode's fields to declare one of the two, and this one's row is not what
     * the annotation walk would draw: picking a kind and then showing that kind's dials is {@code TurnGeneratorRows},
     * built on the runtime side because the replayed packages may not name LDLib2 ({@link TurnGenerator}). With
     * {@code @Configurable} as well the row was drawn twice.
     */
    @Persisted
    @Nullable
    protected TurnGenerator turnGenerator;

    /**
     * The bundles this mode reads — Unreal's {@code SharedSettingsClasses}, which {@code UWalkingMode}'s constructor
     * fills with exactly the first of these.
     *
     * <p>The stance multipliers are a bundle though only walking reads them, by the rule
     * {@link CharacterMovementSettings} states: a modifier may need to slow a sprint without slowing the walk it
     * multiplies, and a modifier reaches only settings.
     */
    @Override
    public List<MovementSettingsType<?>> sharedSettingsClasses() {
        return List.of(CharacterMovementSettings.TYPE, StanceSettings.TYPE);
    }

    /** It stands on floors — see {@link CharacterMoveBlock}. */
    @Override
    public List<MoveStateBlockType<?>> stateBlocks() {
        return List.of(CharacterMoveBlock.TYPE);
    }

    /** The push, the facing and the stance buttons. */
    @Override
    public List<MoveIntentBlockType<?>> inputBlocks() {
        return List.of(CharacterIntentBlock.TYPE);
    }

    @Override
    public String id() {
        return MovementModes.WALKING;
    }

    /** Standing on something, asked before this mode moves — see {@link LeaveGroundTransition}. */
    @Override
    public List<MoveTransition> transitions() {
        return List.of(new LeaveGroundTransition());
    }

    /**
     * The active turn generator, or null when this mode is using the default rule — Unreal's
     * {@code GetTurnGenerator}, whose own note is "it can also be none".
     */
    @Override
    @Nullable
    public TurnGenerator turnGenerator() {
        return turnGenerator;
    }

    /**
     * Sets the turn generator this mode turns with — Unreal's {@code SetTurnGeneratorClass}, whose note carries over:
     * to set it back to the default implementation pass in none.
     *
     * <p>An instance rather than a class, the Java of the same thing: Unreal takes a {@code TSubclassOf} because it
     * constructs the {@code UObject} itself and cannot be handed one another mode uses. A generator holds authored
     * numbers and no simulation state, yet sharing one is still wrong (two movers tuned apart would read as one tuned
     * wrong), so a caller handing one instance to two modes should hand the second a {@link TurnGenerator#copy()}.
     */
    public void setTurnGenerator(@Nullable TurnGenerator generator) {
        this.turnGenerator = generator;
    }

    /**
     * Unreal's walking carries {@code Mover.IsOnGround}. It takes a root motion montage's height and puts the body
     * back on its floor after the move ({@link #putBackOnTheFloor}), so a body that is to rise with its animation is
     * put in flying.
     */
    @Configurable(name = "es.movement.mode.gameplay_tags", tips = "es.movement.mode.gameplay_tags.tips")
    public GameplayTagContainer gameplayTags = new GameplayTagContainer(List.of(MoverTags.IS_ON_GROUND));

    @Override
    public GameplayTagContainer gameplayTags() {
        return gameplayTags;
    }

    /**
     * What the walk speed is scaled by in the stance the body is actually in: prone or crouching (prone first, at most
     * one), times sprinting.
     *
     * <p>One method so {@link #maxSpeed} and {@link #generateMove} cannot disagree, which they did ({@code maxSpeed}
     * applied the sprint multiplier unconditionally). A ceiling a mode can never reach is worse than none, because
     * everything that divides by it is quietly scaled by the gap: an animation play rate normalised against it sat at
     * 1.3 at full walk, and a speed request inverted through it could never ask for full speed. Unreal's
     * {@code GetMaxSpeed()} answers for the current state for the same reason.
     */
    protected float stanceMultiplier(MoveState state, SharedSettings settings) {
        StanceSettings stances = settings.get(StanceSettings.TYPE);
        if (stances == null) {
            return 1f; // a mover whose author took the stance numbers away has one speed
        }
        CharacterMoveBlock stance = state.block(CharacterMoveBlock.TYPE);
        // Multiplied, as vanilla's are: the sprint is x1.3 on the speed attribute and a crouch a third of the push,
        // and a sprint does not end when the body crouches (CharacterMoveBlock)
        float lowered = stance.prone ? stances.proneMultiplier : stance.crouching ? stances.crouchMultiplier : 1f;
        return stance.sprinting ? lowered * stances.sprintMultiplier : lowered;
    }

    @Override
    public float maxSpeed(MoveState state, SharedSettings settings) {
        CharacterMovementSettings character = settings.characterMovement();
        return character == null ? 0f : character.maxSpeed * stanceMultiplier(state, settings);
    }

    @Override
    public void generateMove(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
        // The stance, not the keys: CharacterMoveBlock.observeInput has already turned the request into "is it
        // crouching / sprinting", so the number this scales by and the boolean a watcher is told and an animation
        // graph blends on cannot drift apart.
        CharacterMovementSettings character = settings.characterMovement();
        float speed = character == null ? 0f : character.maxSpeed * stanceMultiplier(state, settings);
        // The block underfoot, and the body's own speed attribute, where a potion of Swiftness lands, as vanilla
        // scales its walk (unread, potions did nothing to a driven body). A ratio against the entity's own base, so
        // the sprint multiplier above is not counted twice (MoveEnvSampler).
        speed *= env.blockSpeedFactor * Math.max(0f, env.speedFactor);

        // out.delta is scratch until the last line, where it becomes the answer, so the tick allocates nothing.
        // Worked out against the speed, because a velocity input's strength is how much of it the velocity asks for.
        MovementUtils.directionIntent(input, speed, out.delta);

        // Recorded before friction is folded in: the character's decision, not what the world let it achieve
        // (ProposedMove.directionIntent). A body walking into a wall ends the tick at zero velocity with this still
        // pointing at the wall, which the animation graph and orientation warping need to keep pushing rather than
        // snap to idle.
        out.directionIntent.set(out.delta);
        out.hasDirectionIntent = true;

        if (character == null) {
            return; // declared above and not there: nothing shared says how fast this walks
        }

        // Friction scales how hard the mover can push against the ground: on ice the same intent asks for the same
        // speed but takes far longer to reach it. Inverse and cubed: the value is vanilla's slipperiness, a retention
        // factor (higher is more slippery), and vanilla's term is 0.216 / friction^3
        // (LivingEntity.getFrictionInfluencedSpeed). Read as grip, ice accelerated faster than dirt.
        float grip = 1f;
        if (env.groundFriction > 1e-4f) {
            float ratio = 0.6f / env.groundFriction; // 1 on ordinary ground, ~0.61 on ice
            grip = ratio * ratio * ratio; // ~0.23 on ice, matching vanilla's cube
        }

        out.velocity.set(state.velocity);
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
                    character.acceleration * grip,
                    character.deceleration * grip,
                    character.stopThreshold,
                    input.dt);
        }

        // No jump here, as there is none in Unreal's WalkingMode: a jump is an instant effect that puts the body in the
        // air mode before this mode is asked (CharacterMovementComponent's jump handler). What is left is a small
        // downward bias, so the sweep keeps reporting ground contact on flat floors and down a slope instead of the
        // mover skipping into falling every few ticks.
        out.velocity.y = Math.min(state.velocity.y, 0f) - 0.1f;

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

        scratch.reset();
        executor.sweep(proposed.delta, scratch);
        state.velocity.set(proposed.velocity);

        if (scratch.horizontalCollision) {
            // walked into something: the velocity becomes what the world allowed, so a mover pressed against a wall
            // reports zero, and one sliding along it keeps the component that got through
            MovementUtils.adoptSweptVelocity(state.velocity, scratch.moved, input.dt);
        }
        MovementUtils.stopAtCeiling(state.velocity, scratch.verticalCollision);

        if (!scratch.onGround) {
            putBackOnTheFloor(settings, executor, scratch);
        }
        if (scratch.onGround) {
            legs.land(1f);
            state.velocity.y = 0f;
            // Unreal's walking leaves what its floor check found on the blackboard; in place, since it does so every
            // tick it walks
            env.blackboard
                    .getOrAdd(CommonBlackboard.LAST_FLOOR_RESULT, FloorCheckResult.class, FloorCheckResult::new)
                    .standingOn(legs.groundNormal, state.locationX(), state.locationY(), state.locationZ());
            return;
        }

        // walked off the edge: into the air mode, with no floor to remember. Nothing of the tick is handed on:
        // vanilla's collision spent all of it on every axis it could, where Unreal's hit-time sweep can stop part way
        // and hands on the rest
        legs.grounded = false;
        env.blackboard.invalidate(CommonBlackboard.LAST_FLOOR_RESULT);
        // ...keeping the velocity of a platform it walked off, "so we carry momentum" as Unreal's walking does. In the
        // body's frame, as the mode's velocity is
        if (env.baseVelocity.lengthSquared() > 0f) {
            state.velocity.add(MovementUtils.worldToLocal(env.up, new Vector3f(env.baseVelocity)));
        }
        proposed.requestMode(settings.airMode(), 0f);
    }

    /**
     * A move that did not end on the floor looks for it, and a floor within {@code floorSweepDistance} is where the
     * body is put back — Unreal's walking after every move: {@code FindFloor}, then
     * {@code TryMoveToAdjustHeightAboveFloor} when it found a walkable one, and the air mode when it did not.
     *
     * <p>The move itself presses down a little every tick ({@link #generateMove}), so on a floor it ends standing and
     * this is not asked. It is asked when something else wrote the height — a root motion montage, which overrides the
     * whole velocity and rises or holds level with its animation, is kept on the ground by this — and at a step down
     * no deeper than the sweep distance, which the body is put down onto rather than falling.
     */
    private static void putBackOnTheFloor(
            SharedSettings settings, MoveExecutor executor, MoveExecutor.SweepResult scratch) {
        CharacterMovementSettings character = settings.characterMovement();
        if (character == null || character.floorSweepDistance <= 0f) {
            return;
        }
        float below = executor.floorBelow(character.floorSweepDistance);
        if (below > character.floorSweepDistance) {
            return;
        }
        MoveExecutor.SweepResult down = PUT_DOWN.get();
        down.reset();
        executor.putDown(below + 1e-4f, down);
        scratch.moved.add(down.moved);
        scratch.onGround = down.onGround;
        scratch.verticalCollision |= down.verticalCollision;
    }

    /** Reused: the floor check runs every tick of a montage played on the ground. */
    private static final ThreadLocal<MoveExecutor.SweepResult> PUT_DOWN =
            ThreadLocal.withInitial(MoveExecutor.SweepResult::new);
}

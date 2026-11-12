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
 * On the ground and under its own power.
 *
 * <p>Its own numbers are the ones nothing else reads. Walk speed and acceleration are shared
 * ({@link SharedSettings}) because falling reads them too; a sprint multiplier is walking's alone.
 * Subclassable — see {@link MovementMode}.
 */
public class WalkingMode implements MovementMode {

    /**
     * <b>Optional modular object for generating rotation towards the desired orientation. If not
     * specified, linear interpolation will be used.</b> Unreal's {@code UWalkingMode::TurnGenerator}
     * ({@code WalkingMode.h:58-60}), whose own comment that sentence is.
     *
     * <p>⚠️ On <b>this</b> mode rather than on {@link MovementMode}, because that is where Unreal
     * puts it: {@code UWalkingMode}, {@code UNavWalkingMode} and their async twins each carry one,
     * and falling, flying and swimming carry none. A mode that wants one declares one.
     *
     * <p>Reached through {@link #turnGenerator()} and {@link #setTurnGenerator}; null is the
     * default rule, which is what {@code SetTurnGeneratorClass}'s "To set it back to the default
     * implementation pass in none" means.
     *
     * <p>⚠️ {@code @Persisted} and <b>not</b> {@code @Configurable}, though it is authored data and
     * an author does choose it. The two annotations are what {@code MovementModeContractTest} asks
     * a mode's fields to declare themselves with, and this one has to be the persisted kind because
     * its row is not the one the annotation walk would draw: picking a <i>kind</i> and then showing
     * that kind's own dials is {@code TurnGeneratorRows}, built on the runtime side because the
     * replayed packages may not name LDLib2 (see {@link TurnGenerator}). Leaving
     * {@code @Configurable} on as well drew the row twice — once as a picker and once as whatever
     * the walk makes of an object it has no accessor row for.
     */
    @Persisted
    @Nullable
    protected TurnGenerator turnGenerator;

    /**
     * The numbers this mode reads that are not its own — Unreal's {@code SharedSettingsClasses},
     * which {@code UWalkingMode}'s constructor fills with exactly the first of these
     * ({@code WalkingMode.cpp:22}).
     *
     * <p>⚠️ The stance multipliers were fields <b>here</b>, on the argument that a sprint
     * multiplier is walking's alone. They are settings now, and the reason is the one this whole
     * refactor is about: a number on a mode is a number a modifier cannot reach, so nothing could
     * ever slow a sprint without also slowing the walk it is a multiple of.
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
     * Sets the turn generator this mode turns with. Unreal's {@code SetTurnGeneratorClass}, and its
     * own note carries over exactly: <b>to set it back to the default implementation pass in
     * none</b>.
     *
     * <p>⚠️ An instance rather than a class, which is the Java of the same thing: Unreal takes a
     * {@code TSubclassOf} because it has to construct the {@code UObject} itself and cannot be
     * handed one that some other mode is also using. A generator holds authored numbers and no
     * simulation state, so sharing one would still be wrong — two movers tuned apart would read as
     * one tuned wrong — which is why {@link TurnGenerator#copy()} exists and why a caller handing
     * the same instance to two modes should hand the second a copy.
     */
    public void setTurnGenerator(@Nullable TurnGenerator generator) {
        this.turnGenerator = generator;
    }

    /**
     * Unreal's walking carries {@code Mover.IsOnGround} ({@code WalkingMode.cpp:24}). It takes a
     * root motion montage's height and puts the body back on its floor after the move
     * ({@link #putBackOnTheFloor}), so a body that is to rise with its animation is put in flying.
     */
    @Configurable(name = "es.movement.mode.gameplay_tags", tips = "es.movement.mode.gameplay_tags.tips")
    public GameplayTagContainer gameplayTags = new GameplayTagContainer(List.of(MoverTags.IS_ON_GROUND));

    @Override
    public GameplayTagContainer gameplayTags() {
        return gameplayTags;
    }

    /**
     * What the walk speed is scaled by <b>in the stance the body is actually in</b> — prone, then
     * sprinting, then crouching, at most one of them.
     *
     * <p>Extracted so that {@link #maxSpeed} and {@link #generateMove} cannot disagree, which they
     * did: {@code maxSpeed} applied the sprint multiplier unconditionally while the move applied
     * whichever one the stance called for. A ceiling a mode can never reach is worse than no
     * ceiling, because everything that divides by it is quietly scaled by the gap — an animation
     * play rate normalised against it sat at 1.3 while the body walked flat out, and a speed
     * request inverted through it could never ask for full speed
     * ({@code WalkForwardComponent} had to stop using it and say so). Unreal's own
     * {@code GetMaxSpeed()} answers for the current state for the same reason
     * ({@code IsCrouching() ? MaxWalkSpeedCrouched : MaxWalkSpeed}).
     */
    protected float stanceMultiplier(MoveState state, SharedSettings settings) {
        StanceSettings stances = settings.get(StanceSettings.TYPE);
        if (stances == null) {
            return 1f; // a mover whose author took the stance numbers away has one speed
        }
        CharacterMoveBlock stance = state.block(CharacterMoveBlock.TYPE);
        // ⚠️ Multiplied, as vanilla's are: the sprint is ×1.3 on the speed attribute and a crouch is
        // a third of the push, and a sprint does not end when the body crouches (CharacterMoveBlock)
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
        // The stance, not the keys. CharacterMoveBlock.observeInput has already turned the request
        // into "is it crouching / is it sprinting", and reading that rather than the flags means
        // there is one definition of each: the number this scales by and the boolean a watcher is
        // told and an animation graph blends on cannot drift apart.
        CharacterMovementSettings character = settings.characterMovement();
        float speed = character == null ? 0f : character.maxSpeed * stanceMultiplier(state, settings);
        // The block underfoot, and the body's own attribute. speedFactor is where a potion of
        // Swiftness lands — vanilla scales the same walk by the same attribute, and before it was
        // read the attribute was sampled every tick and thrown away, so potions did nothing at all
        // to a driven body. It is a ratio against the entity's own base, so the sprint multiplier
        // above is not counted twice (see MoveEnvSampler).
        speed *= env.blockSpeedFactor * Math.max(0f, env.speedFactor);

        // out.delta is scratch until the last line of this method, where it becomes the answer.
        // Two `new Vector3f()` per mover per tick used to live here, which is exactly the allocation
        // MoveSolver.Scratch exists to avoid. ⚠️ Worked out against the speed, because a velocity
        // input's strength is how much of it the velocity asks for.
        MovementUtils.directionIntent(input, speed, out.delta);

        // ⭐ Recorded before the friction is folded in, because this is the character's DECISION
        // rather than what the world let it achieve — see ProposedMove.directionIntent. A body
        // walking into a wall ends the tick with a velocity of zero and this still pointing at the
        // wall, which is what an animation graph and the orientation warping both need in order to
        // keep pushing rather than snap to idle.
        out.directionIntent.set(out.delta);
        out.hasDirectionIntent = true;

        if (character == null) {
            return; // declared above and not there: nothing shared says how fast this walks
        }

        // Friction scales how hard the mover can push against the ground, which is what makes ice
        // feel like ice: the same intent still asks for the same speed, but reaching it takes far
        // longer.
        //
        // INVERSE, and cubed. The value is vanilla's slipperiness — a RETENTION factor, so higher
        // means more slippery — and vanilla's own term is 0.216 / friction^3
        // (LivingEntity.getFrictionInfluencedSpeed). Reading it as grip and multiplying gave ice
        // *more* acceleration than dirt, which is exactly backwards and is the sort of thing that
        // looks fine until you stand on ice.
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

        // ⚠️ No jump here, as there is none in Unreal's WalkingMode: a jump is an instant effect that
        // puts the body in the air mode before this mode is asked (CharacterMovementComponent's
        // jump handler). What is left is a small downward bias, so the sweep keeps reporting ground
        // contact on flat floors and on the way down a slope, instead of the mover skipping into
        // falling every few ticks.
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
            // walked into something: the velocity becomes whatever the world let us have, so a
            // mover pressed against a wall reports the speed it is failing to achieve as zero, and
            // one sliding along it keeps the component that got through
            MovementUtils.adoptSweptVelocity(state.velocity, scratch.moved, input.dt);
        }
        MovementUtils.stopAtCeiling(state.velocity, scratch.verticalCollision);

        if (!scratch.onGround) {
            putBackOnTheFloor(settings, executor, scratch);
        }
        if (scratch.onGround) {
            legs.land(1f);
            state.velocity.y = 0f;
            // Unreal's walking leaves what its floor check found on the blackboard
            // (WalkingMode.cpp:423) — in place, since it does so every tick it walks
            env.blackboard
                    .getOrAdd(CommonBlackboard.LAST_FLOOR_RESULT, FloorCheckResult.class, FloorCheckResult::new)
                    .standingOn(legs.groundNormal, state.locationX(), state.locationY(), state.locationZ());
            return;
        }

        // walked off the edge: into the air mode — and there is no floor to remember. Nothing of the
        // tick is handed on: vanilla's collision spent all of it on every axis it could, where
        // Unreal's hit-time sweep can stop part way and hands on what is left (WalkingMode.cpp:278)
        legs.grounded = false;
        env.blackboard.invalidate(CommonBlackboard.LAST_FLOOR_RESULT);
        // ...keeping the velocity of a platform it walked off, "so we carry momentum" — Unreal's
        // walking, WalkingMode.cpp:393-402. In the body's frame, as the mode's velocity is
        if (env.baseVelocity.lengthSquared() > 0f) {
            state.velocity.add(MovementUtils.worldToLocal(env.up, new Vector3f(env.baseVelocity)));
        }
        proposed.requestMode(settings.airMode(), 0f);
    }

    /**
     * <b>A move that did not end on the floor looks for it</b>, and a floor within
     * {@code floorSweepDistance} is where the body is put back — Unreal's walking after every move:
     * {@code FindFloor}, then {@code TryMoveToAdjustHeightAboveFloor} when it found a walkable one
     * ({@code WalkingMode.cpp:265-272}), and the air mode when it did not.
     *
     * <p>The move itself presses down a little every tick ({@link #generateMove}), so on a floor it
     * ends standing and this is not asked. It is asked when something else wrote the height — a
     * root motion montage, which overrides the whole velocity and rises or holds level with its
     * animation, is what keeps a walking body on the ground there — and at a step down no deeper than
     * the sweep distance, which the body is put down onto rather than falling.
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

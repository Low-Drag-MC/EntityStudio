package com.lowdragmc.entitystudio.core.movement.modes;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * In a fluid, under its own power, with a full three axes of control.
 *
 * <p><b>Nothing here decides that the mover is in water.</b> Getting in is
 * {@link com.lowdragmc.entitystudio.core.movement.transitions.EnterFluidTransition}, a rule on the
 * table that holds whatever mode is running — which is why walking and falling contain no mention of
 * water and a mode added later gets the behaviour for free. Getting <i>out</i> is here, because only
 * the mode that is swimming can notice the fluid ended, exactly as walking is what notices a ledge.
 *
 * <p>Its numbers are its own. Nothing else reads a swim speed, and the shared block
 * ({@link MoveSettings}) would collect one per mode until it looked like the eighty-property struct
 * this design exists to avoid.
 *
 * <p>Vertical control is deliberate rather than derived from buoyancy: the intent already carries
 * jump and sneak, players expect them to mean up and down in water, and simulating displacement
 * would need a volume this layer does not have. Left alone the mover sinks slowly, which is what an
 * armoured creature does and close enough to what vanilla does to an idle swimmer.
 */
public class SwimmingMode implements MovementMode {

    /** Horizontal speed under full intent, blocks/s. Vanilla's swim is around 2.2. */
    @Configurable(name = "es.movement.swim_speed")
    @ConfigNumber(range = {0, 20}, wheel = 0.1)
    protected float swimSpeed = 2.2f;

    /** Vertical speed while asking to rise or dive, blocks/s. */
    @Configurable(name = "es.movement.vertical_swim_speed")
    @ConfigNumber(range = {0, 20}, wheel = 0.1)
    protected float verticalSwimSpeed = 2.0f;

    /** Downward drift with nothing asked for, blocks/s. Zero floats, negative would rise. */
    @Configurable(name = "es.movement.sink_speed")
    @ConfigNumber(range = {0, 10}, wheel = 0.05)
    protected float sinkSpeed = 0.6f;

    /**
     * Fraction of {@link MoveSettings#acceleration} usable in a fluid.
     *
     * <p>Well under 1: what makes water feel like water is not the top speed but how long it takes
     * to reach it and how long it takes to stop.
     */
    @Configurable(name = "es.movement.swim_control")
    @ConfigNumber(range = {0, 1}, wheel = 0.05)
    protected float swimControl = 0.35f;

    /** Everything above, multiplied by this while the fluid is lava rather than water. */
    @Configurable(name = "es.movement.lava_factor")
    @ConfigNumber(range = {0, 1}, wheel = 0.05)
    protected float lavaFactor = 0.35f;

    @Override
    public String id() {
        return MovementModes.SWIMMING;
    }

    @Override
    public boolean isSwimming() {
        return true;
    }

    @Override
    public float maxSpeed(MoveState state, MoveSettings settings) {
        return swimSpeed;
    }

    /**
     * Entering a fluid refreshes the jump budget.
     *
     * <p>Without it a mover that jumped, fell into water and swam back out could not jump again
     * until it touched a floor, because the budget is only cleared by landing. Water is a landing of
     * a sort; more to the point, the alternative is a silent inability to jump whose cause is
     * several seconds in the past.
     */
    @Override
    public void onEnter(MoveState state, String from) {
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        if (legs != null) {
            legs.jumpCount = 0;
            legs.airTicks = 0;
        }
    }

    @Override
    public void generateMove(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                             ProposedMove out) {
        // out.delta is scratch until the last line — see WalkingMode.generateMove
        MovementUtils.clampIntent(input.intent, out.delta);

        float thickness = env.inLava ? lavaFactor : 1f;
        float speed = swimSpeed * thickness * env.blockSpeedFactor;
        float control = settings.acceleration * swimControl * thickness;

        out.velocity.set(state.velocity);
        out.delta.set(out.delta.x * speed, 0f, out.delta.z * speed);   // now the target velocity
        MovementUtils.accelerateHorizontal(out.velocity, out.delta, control,
                settings.braking * swimControl * thickness, settings.stopThreshold, input.dt);

        float targetY = -sinkSpeed;
        if (input.has(MoveFlags.JUMP)) {
            targetY = verticalSwimSpeed;
        } else if (input.has(MoveFlags.SNEAK)) {
            targetY = -verticalSwimSpeed;
        }
        // the same approach the horizontal axis uses, so rising and turning feel like one medium
        out.velocity.y = MovementUtils.approach(out.velocity.y, targetY * thickness,
                control * input.dt);

        out.delta.set(out.velocity).mul(input.dt);
    }

    @Override
    public void simulate(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                         ProposedMove proposed, MoveExecutor executor,
                         MoveExecutor.SweepResult scratch) {
        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);

        scratch.reset();
        executor.sweep(proposed.delta, scratch);
        state.velocity.set(proposed.velocity);

        if (scratch.horizontalCollision) {
            MovementUtils.adoptSweptVelocity(state.velocity, scratch.moved, input.dt);
        }
        MovementUtils.stopAtCeiling(state.velocity, scratch.verticalCollision);

        if (scratch.onGround) {
            // standing on the bottom and still swimming — a shallow pool is both, and reporting
            // ground contact is what stops the animation graph playing a swim cycle on a creature
            // whose feet are planted
            legs.land(1f);
            if (state.velocity.y < 0f) {
                state.velocity.y = 0f;
            }
        } else {
            legs.grounded = false;
        }

        // the fluid ended. Only the mode that is in it can know, which is why this is here and not a
        // transition — the same division as walking noticing a ledge
        if (!env.inFluid()) {
            proposed.requestMode(MovementModes.FALLING, 0f);
        }
    }
}

package com.lowdragmc.entitystudio.core.movement.modes;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlockType;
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

import java.util.List;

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
    @Configurable(name = "es.movement.swim_speed", tips = "es.movement.swim_speed.tips")
    @ConfigNumber(range = {0, 20}, wheel = 0.1)
    protected float swimSpeed = 2.2f;

    /** Vertical speed while asking to rise or dive, blocks/s. */
    @Configurable(name = "es.movement.vertical_swim_speed",
            tips = "es.movement.vertical_swim_speed.tips")
    @ConfigNumber(range = {0, 20}, wheel = 0.1)
    protected float verticalSwimSpeed = 2.0f;

    /** Downward drift with nothing asked for, blocks/s. Zero floats, negative would rise. */
    @Configurable(name = "es.movement.sink_speed", tips = "es.movement.sink_speed.tips")
    @ConfigNumber(range = {0, 10}, wheel = 0.05)
    protected float sinkSpeed = 0.6f;

    /**
     * How hard the fluid resists motion, per second.
     *
     * <p><b>Proportional to speed, which is the whole point of a fluid.</b> This mode used to move
     * the velocity toward its target at a fixed number of blocks per second squared, so the water
     * took just as long to shed thirty-five blocks a second as to shed two: an entity that fell
     * twenty blocks into an ocean carried its fall for a full 1.8 seconds and thirty-one blocks of
     * descent, straight through the water column, while the mode's own documentation said it sinks
     * slowly. Every test entered the water at rest, so nothing caught it.
     *
     * <p>4 per second is vanilla's water: a factor of 0.8 retained per tick. It is applied as
     * {@code v * (1 - k·dt) + target * k·dt}, whose steady state is exactly the target — so the
     * numbers below still mean the speeds they say, and nothing oscillates around them.
     */
    @Configurable(name = "es.movement.water_drag", tips = "es.movement.water_drag.tips")
    @ConfigNumber(range = {0, 40}, wheel = 0.5)
    protected float waterDrag = 4f;

    /** Everything above, multiplied by this while the fluid is lava rather than water. */
    @Configurable(name = "es.movement.lava_factor", tips = "es.movement.lava_factor.tips")
    @ConfigNumber(range = {0, 1}, wheel = 0.05)
    protected float lavaFactor = 0.35f;

    /** It stands on floors and counts jumps — see {@link CharacterMoveBlock}. */
    @Override
    public List<MoveStateBlockType<?>> stateBlocks() {
        return List.of(CharacterMoveBlock.TYPE);
    }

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
        // swimSpeedFactor is horizontal only, which is where vanilla puts it: the drag chain it
        // stands in for is `multiply(f4, 0.8, f4)` — dolphin's grace and the water-efficiency
        // attribute change f4 and leave the vertical 0.8 alone, so a blessed swimmer is fast across
        // the ocean and no faster at surfacing.
        float speed = swimSpeed * thickness * env.blockSpeedFactor * Math.max(0f, env.swimSpeedFactor);

        // DESCEND, not SNEAK. They come off the same key on a keyboard and they are still two
        // different requests: one asks the body to crouch, the other asks it to sink. Since
        // CharacterMoveBlock turned SNEAK into a crouching STANCE, reading it here would leave a
        // character crouching underwater — a pose it never adopts and one an animation graph would
        // then blend. A controller that binds them separately gets the behaviour for free.
        float targetY = -sinkSpeed;
        if (input.has(MoveFlags.JUMP)) {
            targetY = verticalSwimSpeed;
        } else if (input.has(MoveFlags.DESCEND)) {
            targetY = -verticalSwimSpeed;
        }

        // One model, all three axes: shed a fraction of whatever speed there is, and add a fraction
        // of what was asked for. Steady state is exactly the target, and the faster the mover is
        // going the harder the water pulls it back — which is what makes entering fast different
        // from entering slowly, and is the whole difference between water and a slower kind of air.
        float pull = waterDrag * thickness * input.dt;
        float shed = Math.max(0f, 1f - pull);
        out.velocity.set(state.velocity);
        out.velocity.x = out.velocity.x * shed + out.delta.x * speed * pull;
        out.velocity.z = out.velocity.z * shed + out.delta.z * speed * pull;
        out.velocity.y = out.velocity.y * shed + targetY * thickness * pull;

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

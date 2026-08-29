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
 * Free flight with gravity switched off — <b>creative mode</b>, and anything else that flies the
 * same way.
 *
 * <p><b>Nothing here decides that the body is flying.</b> Vanilla owns that: the double tap on jump
 * is in {@code LocalPlayer.aiStep}, the flag is {@code Abilities.flying}, it is replicated by
 * {@code ServerboundPlayerAbilitiesPacket} and saved with the player, and touching down clears it.
 * None of that runs through {@code travel}, so cancelling {@code travel} left every bit of it
 * working and took away only the physics — which is exactly this class. Re-implementing the toggle
 * would give one body two answers to "is it flying" and let them disagree.
 *
 * <p>Getting in is {@link com.lowdragmc.entitystudio.core.movement.transitions.EnterFlightTransition},
 * a rule on the table, so a mode written later inherits it. Getting out is here, because only the
 * mode that is flying can notice the permission went away — the same division swimming already uses.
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

    /** Level speed under full intent, blocks/s. Vanilla's creative flight is about 10.9. */
    @Configurable(name = "es.movement.fly_speed")
    @ConfigNumber(range = {0, 100}, wheel = 0.5)
    protected float flySpeed = 10.9f;

    /** Multiplier while sprinting. Vanilla doubles the flying speed. */
    @Configurable(name = "es.movement.fly_sprint_multiplier")
    @ConfigNumber(range = {0, 10}, wheel = 0.1)
    protected float sprintMultiplier = 2f;

    /** Climb and dive speed, blocks/s. Vanilla's is about 7.5. */
    @Configurable(name = "es.movement.fly_vertical_speed")
    @ConfigNumber(range = {0, 100}, wheel = 0.5)
    protected float verticalSpeed = 7.5f;

    /**
     * How fast level speed converges on what was asked for, per second.
     *
     * <p>1.8 is vanilla's 0.91-per-tick air friction: {@code (1 − 0.91) × 20}. It is the reason
     * creative flight coasts rather than stopping dead, and it is a feel knob rather than a physical
     * constant, which is why it is authored.
     */
    @Configurable(name = "es.movement.fly_drag")
    @ConfigNumber(range = {0, 40}, wheel = 0.1)
    protected float drag = 1.8f;

    /**
     * The same for the vertical, per second — <b>separate, because vanilla's are.</b>
     *
     * <p>8 is the 0.6-per-tick retention {@code Player.travel} applies to the vertical and nothing
     * else. Sharing one number would either make rising sluggish or make level flight twitchy; the
     * asymmetry is what makes creative flight feel the way it does.
     */
    @Configurable(name = "es.movement.fly_vertical_drag")
    @ConfigNumber(range = {0, 40}, wheel = 0.1)
    protected float verticalDrag = 8f;

    /** It stands on floors and counts jumps — see {@link CharacterMoveBlock}. */
    @Override
    public List<MoveStateBlockType<?>> stateBlocks() {
        return List.of(CharacterMoveBlock.TYPE);
    }

    @Override
    public String id() {
        return MovementModes.FLYING;
    }

    @Override
    public boolean isFlying() {
        return true;
    }

    @Override
    public float maxSpeed(MoveState state, MoveSettings settings) {
        return flySpeed * sprintMultiplier;
    }

    /** Vanilla's {@code resetFallDistance()}, one line below the vertical damping in {@code travel}. */
    @Override
    public boolean clearsFallDistance(MoveState state) {
        return true;
    }

    /** Taking off refreshes the jump budget — the same reason entering water does. */
    @Override
    public void onEnter(MoveState state, String from) {
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        if (legs != null) {
            legs.jumpCount = 0;
            legs.airTicks = 0;
            legs.grounded = false;
        }
    }

    @Override
    public void generateMove(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                             ProposedMove out) {
        // out.delta is scratch until the last line — see WalkingMode.generateMove
        MovementUtils.clampIntent(input.intent, out.delta);

        // The stance, not the key — the same source WalkingMode scales by, so "sprinting" means one
        // thing to the speed, to the watcher across the map and to the animation graph.
        CharacterMoveBlock stance = state.block(CharacterMoveBlock.TYPE);
        float speed = flySpeed * (stance.sprinting ? sprintMultiplier : 1f) * env.blockSpeedFactor;

        // JUMP and DESCEND rather than JUMP and SNEAK, exactly as swimming reads them: a flying body
        // is not crouching, and vanilla agrees — LocalPlayer.aiStep counts shift as −1 on the flight
        // axis while Player.updatePlayerPose refuses to crouch a flying player at all.
        float targetY = 0f;
        if (input.has(MoveFlags.JUMP)) {
            targetY = verticalSpeed;
        } else if (input.has(MoveFlags.DESCEND)) {
            targetY = -verticalSpeed;
        }

        float pull = Math.min(1f, drag * input.dt);
        float verticalPull = Math.min(1f, verticalDrag * input.dt);
        out.velocity.set(state.velocity);
        out.velocity.x += (out.delta.x * speed - out.velocity.x) * pull;
        out.velocity.z += (out.delta.z * speed - out.velocity.z) * pull;
        out.velocity.y += (targetY - out.velocity.y) * verticalPull;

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
        legs.jumpCount = 0;

        // The permission went away — either the player toggled it off or vanilla did on touchdown.
        if (!env.flying) {
            proposed.requestMode(scratch.onGround ? MovementModes.WALKING : MovementModes.FALLING,
                    0f);
        }
    }
}

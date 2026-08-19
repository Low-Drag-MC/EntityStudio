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
 * Airborne, under gravity, with whatever air control this mode allows.
 *
 * <p>Air control and terminal velocity are its own — nothing else reads them. Walk speed and the
 * jump budget are shared ({@link MoveSettings}) because walking reads them too.
 */
public class FallingMode implements MovementMode {

    /** Fraction of {@link MoveSettings#acceleration} usable while airborne. 0 is no air control. */
    @Configurable(name = "es.movement.air_control")
    @ConfigNumber(range = {0, 1}, wheel = 0.05)
    protected float airControl = 0.2f;

    /** Terminal downward speed, blocks/s. Vanilla's is about 78. */
    @Configurable(name = "es.movement.terminal_velocity")
    @ConfigNumber(range = {0, 200}, wheel = 1)
    protected float terminalVelocity = 78.4f;

    @Override
    public String id() {
        return MovementModes.FALLING;
    }

    @Override
    public boolean isFalling() {
        return true;
    }

    @Override
    public void generateMove(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                             ProposedMove out) {
        // out.delta is scratch until the last line — see WalkingMode.generateMove
        MovementUtils.clampIntent(input.intent, out.delta);

        out.velocity.set(state.velocity);

        // Air control is a fraction of ground acceleration, and braking in the air is the SAME
        // fraction — a mover that decelerated in the air at full ground braking would stop dead
        // mid-jump, which reads as hitting an invisible wall.
        float speed = settings.maxWalkSpeed * env.blockSpeedFactor;
        out.delta.set(out.delta.x * speed, 0f, out.delta.z * speed);   // now the target velocity
        MovementUtils.accelerateHorizontal(out.velocity, out.delta, settings.acceleration * airControl,
                settings.braking * airControl, settings.stopThreshold, input.dt);

        // An air jump, when the budget allows one. This is where a double jump lives: walking can
        // only ever spend the first, because by the second the mover is no longer walking. The
        // solver has already reduced JUMP to a fresh press, so holding the key does not spend
        // every jump on the tick after take-off.
        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);
        if (MovementUtils.jumpPressed(input, legs) && legs.jumpCount < settings.maxJumps) {
            out.velocity.y = settings.jumpVelocity;
        } else {
            out.velocity.y -= env.gravity * input.dt;
            if (out.velocity.y < -terminalVelocity) {
                out.velocity.y = -terminalVelocity;
            }
        }

        out.delta.set(out.velocity).mul(input.dt);
    }

    @Override
    public void simulate(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                         ProposedMove proposed, MoveExecutor executor,
                         MoveExecutor.SweepResult scratch) {
        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);
        boolean airJumped = MovementUtils.jumpPressed(input, legs) && legs.jumpCount < settings.maxJumps;

        scratch.reset();
        executor.sweep(proposed.delta, scratch);
        state.velocity.set(proposed.velocity);
        legs.airTicks++;
        if (airJumped) {
            legs.jumpCount++;
            legs.jumpWasHeld = true;   // spent
        } else {
            legs.jumpWasHeld = input.has(MoveFlags.JUMP);
        }

        if (scratch.horizontalCollision) {
            MovementUtils.adoptSweptVelocity(state.velocity, scratch.moved, input.dt);
        }

        if (scratch.onGround) {
            legs.land(1f);
            state.velocity.y = 0f;
            // land, and spend what is left of the tick walking — otherwise a landing costs a tick
            // of standing still, which is visible as a hitch at the bottom of every jump
            proposed.requestMode(MovementModes.WALKING, 0f);
            return;
        }

        MovementUtils.stopAtCeiling(state.velocity, scratch.verticalCollision);
        legs.grounded = false;
        legs.groundNormal.zero();
    }
}

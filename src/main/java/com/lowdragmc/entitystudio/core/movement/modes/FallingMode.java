package com.lowdragmc.entitystudio.core.movement.modes;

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
import org.joml.Vector3f;

/** Airborne, under gravity, with whatever air control the settings allow. */
public final class FallingMode implements MovementMode {

    public static final FallingMode INSTANCE = new FallingMode();

    private FallingMode() {
    }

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
        Vector3f intent = new Vector3f();
        MovementUtils.clampIntent(input.intent, intent);

        out.velocity.set(state.velocity);

        // Air control is a fraction of ground acceleration, and braking in the air is the SAME
        // fraction — a mover that decelerated in the air at full ground braking would stop dead
        // mid-jump, which reads as hitting an invisible wall.
        float speed = settings.maxWalkSpeed * env.blockSpeedFactor;
        Vector3f target = new Vector3f(intent.x * speed, 0f, intent.z * speed);
        float accel = settings.acceleration * settings.airControl;
        MovementUtils.accelerateHorizontal(out.velocity, target, accel,
                settings.braking * settings.airControl, settings.stopThreshold, input.dt);

        // An air jump, when the budget allows one. This is where a double jump lives: walking can
        // only ever spend the first, because by the second the mover is no longer walking. The
        // solver has already reduced JUMP to a fresh press, so holding the key does not spend
        // every jump on the tick after take-off.
        if (input.has(MoveFlags.JUMP) && state.jumpCount < settings.maxJumps) {
            out.velocity.y = settings.jumpVelocity;
        } else {
            out.velocity.y -= env.gravity * input.dt;
            if (out.velocity.y < -settings.terminalVelocity) {
                out.velocity.y = -settings.terminalVelocity;
            }
        }

        out.delta.set(out.velocity).mul(input.dt);
    }

    @Override
    public void simulate(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                         ProposedMove proposed, MoveExecutor executor,
                         MoveExecutor.SweepResult scratch) {
        boolean airJumped = input.has(MoveFlags.JUMP) && state.jumpCount < settings.maxJumps;

        scratch.reset();
        executor.sweep(proposed.delta, scratch);
        state.velocity.set(proposed.velocity);
        state.airTicks++;
        if (airJumped) {
            state.jumpCount++;
        }

        if (scratch.horizontalCollision) {
            state.velocity.x = 0f;
            state.velocity.z = 0f;
        }

        if (scratch.onGround) {
            state.grounded = true;
            state.groundNormal.set(0f, 1f, 0f);
            state.jumpCount = 0;
            state.airTicks = 0;
            state.velocity.y = 0f;
            // land, and spend what is left of the tick walking — otherwise a landing costs a tick
            // of standing still, which is visible as a hitch at the bottom of every jump
            proposed.requestMode(MovementModes.WALKING, 0f);
            return;
        }

        if (scratch.verticalCollision && state.velocity.y > 0f) {
            state.velocity.y = 0f;   // hit a ceiling
        }
        state.grounded = false;
        state.groundNormal.zero();
    }
}

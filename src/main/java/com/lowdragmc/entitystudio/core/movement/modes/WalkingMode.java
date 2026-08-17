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
import org.joml.Vector3f;

/** On the ground and under its own power. Stateless singleton — see {@link MovementMode}. */
public final class WalkingMode implements MovementMode {

    public static final WalkingMode INSTANCE = new WalkingMode();

    private WalkingMode() {
    }

    @Override
    public String id() {
        return MovementModes.WALKING;
    }

    @Override
    public boolean isGrounded() {
        return true;
    }

    @Override
    public float maxSpeed(MoveState state, MoveSettings settings) {
        return settings.maxWalkSpeed * settings.sprintMultiplier;
    }

    @Override
    public void generateMove(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                             ProposedMove out) {
        Vector3f intent = new Vector3f();
        MovementUtils.clampIntent(input.intent, intent);

        float speed = settings.maxWalkSpeed;
        if (input.has(MoveFlags.SPRINT) && !input.has(MoveFlags.SNEAK)) {
            speed *= settings.sprintMultiplier;
        } else if (input.has(MoveFlags.SNEAK)) {
            speed *= settings.sneakMultiplier;
        }
        speed *= env.blockSpeedFactor;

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
            float ratio = 0.6f / env.groundFriction;   // 1 on ordinary ground, ~0.61 on ice
            grip = ratio * ratio * ratio;              // ~0.23 on ice, matching vanilla's cube
        }

        out.velocity.set(state.velocity);
        Vector3f target = new Vector3f(intent.x * speed, 0f, intent.z * speed);
        MovementUtils.accelerateHorizontal(out.velocity, target,
                settings.acceleration * grip, settings.braking * grip,
                settings.stopThreshold, input.dt);

        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);
        if (jumpPressed(input, legs) && legs.jumpCount < settings.maxJumps) {
            out.velocity.y = settings.jumpVelocity;
        } else {
            // a small downward bias, so the sweep keeps reporting ground contact on flat floors and
            // on the way down a slope, instead of the mover skipping into falling every few ticks
            out.velocity.y = Math.min(state.velocity.y, 0f) - 0.1f;
        }

        out.delta.set(out.velocity).mul(input.dt);
    }

    @Override
    public void simulate(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                         ProposedMove proposed, MoveExecutor executor,
                         MoveExecutor.SweepResult scratch) {
        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);
        boolean jumped = jumpPressed(input, legs) && legs.jumpCount < settings.maxJumps;

        scratch.reset();
        executor.sweep(proposed.delta, scratch);
        state.velocity.set(proposed.velocity);

        if (scratch.horizontalCollision) {
            // walked into something: the velocity becomes whatever the world let us have, so a
            // mover pressed against a wall reports the speed it is failing to achieve as zero, and
            // one sliding along it keeps the component that got through
            MovementUtils.adoptSweptVelocity(state.velocity, scratch.moved, input.dt);
        }
        // jumping is the one thing walking does that sends a mover upward, so it is the one branch
        // that can meet a ceiling — and the branch below returns before anything else could catch it
        MovementUtils.stopAtCeiling(state.velocity, scratch.verticalCollision);

        if (jumped) {
            legs.jumpCount++;
            legs.grounded = false;
            legs.airTicks = 0;
            legs.jumpWasHeld = true;   // this press is spent; holding must not buy a second jump
            proposed.requestMode(MovementModes.FALLING, 0f);
            return;
        }
        legs.jumpWasHeld = input.has(MoveFlags.JUMP);

        if (scratch.onGround) {
            legs.land(1f);
            state.velocity.y = 0f;
            return;
        }

        // walked off the edge: hand the rest of the tick to falling rather than hanging in the air
        // until the next one
        legs.grounded = false;
        proposed.requestMode(MovementModes.FALLING, 0f);
    }

    /**
     * A jump fires on a fresh press, not on a held key.
     *
     * <p>Decided here rather than in the solver: whether jumping exists at all is a property of
     * having legs, and a solver that knew about it would be a solver a flying sword pays for.
     */
    static boolean jumpPressed(MoveInput input, CharacterMoveBlock legs) {
        return input.has(MoveFlags.JUMP) && !legs.jumpWasHeld;
    }
}

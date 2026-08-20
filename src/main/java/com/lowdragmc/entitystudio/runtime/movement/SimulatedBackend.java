package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Somebody else's mover, seen from here — <b>reads the answer, does not compute it.</b>
 *
 * <p>Unreal's simulated proxy. The position is the server's and vanilla is already interpolating it;
 * running the solver here as well would fight that and produce two disagreeing positions. So this
 * backend moves nothing. What it does is fill in the mover's state from what has been replicated, so
 * that <b>everything downstream can ask a mover instead of guessing</b>.
 *
 * <p><b>The velocity is free and was being thrown away.</b> {@code EntityMovementTarget.sweep} sets
 * {@code Entity.setDeltaMovement} to the displacement it just applied, and {@code studio_entity}
 * has {@code trackDeltas()} on — which is vanilla's default — so {@code ServerEntity} already
 * broadcasts a {@code ClientboundSetEntityMotionPacket} whenever it changes. The number arriving on
 * this client is therefore the server's own per-tick displacement, first-hand.
 *
 * <p>Before this existed the animation layer recovered a velocity by differencing the interpolated
 * position over a quarter of a second, because it had no mover to ask. That estimate is exact in
 * steady state and a quarter to half a second late at every start, stop and turn — which is
 * precisely where locomotion blending is judged. Unreal never differentiates position for this:
 * {@code FRepMovement} carries {@code LinearVelocity}, and the anim graph reads it.
 *
 * <p>Stateless, so one instance serves every proxy in the world.
 */
public final class SimulatedBackend implements MoveBackend {

    public static final SimulatedBackend INSTANCE = new SimulatedBackend();

    /** Vanilla's displacement is per tick; everything in {@code core/movement} is per second. */
    private static final float TICKS_PER_SECOND = 20f;

    private SimulatedBackend() {
    }

    @Override
    public String id() {
        return "es:simulated";
    }

    @Override
    public void tick(MovementComponent mover, Entity entity) {
        MoveState state = mover.state();

        Vec3 replicated = entity.getDeltaMovement();
        state.velocity.set((float) (replicated.x * TICKS_PER_SECOND),
                (float) (replicated.y * TICKS_PER_SECOND),
                (float) (replicated.z * TICKS_PER_SECOND));

        // grounded comes from vanilla too: every movement packet carries it, so this is the server's
        // answer rather than a guess about whether the interpolated position is resting on anything.
        //
        // block() rather than peek(): a proxy exists to be asked questions, and nothing on this side
        // ever runs a mode that would have allocated the slot. Peeking would mean isGrounded() is
        // false forever on every proxy — a wrong answer rather than a missing one.
        state.block(CharacterMoveBlock.TYPE).grounded = entity.onGround();

        // A proxy is not steered from here. Anything pushed in locally — a wind volume that also
        // runs on the client, a leftover from a possession that just ended — would otherwise sit in
        // the accumulator until this copy became autonomous and then arrive as one enormous shove.
        mover.consumeInput();
    }
}

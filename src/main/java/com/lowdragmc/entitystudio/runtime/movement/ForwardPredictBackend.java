package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveInput;
import net.minecraft.world.entity.Entity;

/**
 * <b>A proxy that runs the simulation forward</b> — Unreal's {@code ENetworkLOD::ForwardPredict},
 * which is the level it ships as the default for simulated proxies.
 *
 * <h2>What was wrong with carrying on at the last velocity</h2>
 *
 * <p>{@link SimulatedBackend} extrapolates: it takes the replicated velocity and carries the body
 * along it until the next packet ({@code MovementComponent.drift}). That is the right guess when
 * nothing is known about <i>why</i> the body is moving, and it is exactly wrong on an arc. A
 * knock-up bends hardest at its apex, and a straight line held for the three ticks between packets
 * overshoots on the way up, undershoots on the way down, and is snapped back each time one arrives
 * — which is what "the pig stutters at the top" is.
 *
 * <p>⭐⭐ <b>But the body is not doing something unknowable: it is running a move this copy already
 * has.</b> {@code MoveState.layered} replicates ({@code ESStateField.NET}), a layered move is a pure
 * function of the frame, and a knock-up's velocity depends on its own elapsed time and nothing else.
 * So this copy can compute the same curve the server is computing rather than a chord across it.
 *
 * <h2>⚠️ Only while a layered move owns the velocity</h2>
 *
 * <p>{@code drift}'s reasoning is preserved rather than overridden, because it is right about the
 * case it describes: a <b>mode</b> asked to move a body with zero intent applies friction and brings
 * it to a halt, which is a worse guess than carrying on. That argument is about <i>input</i>, and a
 * layered move does not take any — which is the whole reason this is safe here and not in general.
 * Unreal closes the same gap by replicating the input command to the proxy
 * ({@code bSyncInputsForSimProxy}); until we do, this is the half of ForwardPredict that costs
 * nothing to be right about.
 */
public final class ForwardPredictBackend implements MoveBackend {

    public static final ForwardPredictBackend INSTANCE = new ForwardPredictBackend();

    private ForwardPredictBackend() {
    }

    @Override
    public String id() {
        return "es:forward_predict";
    }

    @Override
    public void tick(MovementComponent mover, Entity entity) {
        // ⚠️⚠️ The replicated velocity is seeded ONLY on the tick a packet lands. Every other tick
        // it is a per-tick displacement from three ticks ago, and writing it over a velocity this
        // copy has been integrating would undo the integration — the prediction would be a straight
        // line again, with extra steps.
        boolean fresh = mover.ticksSinceAuthoritative() == 0;
        SimulatedBackend.INSTANCE.observe(mover, entity, fresh);
        if (!mover.ownsTarget()) {
            return;   // riding a body somebody else moves; observing it is the whole job
        }
        IMovementTarget target = mover.target();
        if (target == null || !mover.hasLayeredMoves()) {
            SimulatedBackend.INSTANCE.carryOn(mover, entity);
            return;
        }
        if (mover.ticksSinceAuthoritative() > MAX_PREDICTED_TICKS) {
            // the move may well have ended without us hearing; drawing the rest of an arc nobody
            // has confirmed is invention, and the same bound drift() draws
            SimulatedBackend.INSTANCE.carryOn(mover, entity);
            return;
        }
        mover.sampleEnv(entity, false);
        MoveInput input = mover.consumeInput();
        // ⚠️ Cleared, not used: a proxy is not steered from here, and consuming without clearing
        // would feed this copy's own leftover intent into somebody else's body. Draining it is
        // still necessary — SimulatedBackend says why.
        input.clear();
        input.tick = entity.tickCount;
        mover.solve(input, target);
    }

    /**
     * How far a prediction may run unconfirmed, in ticks.
     *
     * <p>The same half-second {@code drift} allows, and for the same reason: a position arrives
     * every few ticks on any working connection, so this is far outside one and well inside the
     * distance a guess stays worth making.
     */
    private static final int MAX_PREDICTED_TICKS = 10;
}

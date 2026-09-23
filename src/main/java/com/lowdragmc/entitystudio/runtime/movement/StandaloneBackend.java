package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveInput;
import net.minecraft.world.entity.Entity;

/**
 * One tick in, one tick simulated. The driver for anything authoritative.
 *
 * <p>Mover's {@code MoverStandaloneLiaisonComponent}: no history, no snapshots, nothing to correct
 * against, because whatever this decides <i>is</i> the answer. Every mover starts here, including
 * ones that will later be predicted — a client that has not been given the controls of something is
 * in exactly this position too.
 *
 * <p>Stateless, so one instance serves every mover in the world.
 */
public final class StandaloneBackend implements MoveBackend {

    public static final StandaloneBackend INSTANCE = new StandaloneBackend();

    private StandaloneBackend() {
    }

    @Override
    public String id() {
        return "es:standalone";
    }

    @Override
    public void tick(MovementComponent mover, Entity entity) {
        IMovementTarget target = mover.target();
        if (target == null) {
            return;   // nothing to push: an editor preview, or a tree with no host
        }
        mover.sampleEnv(entity, false);
        MoveInput input = mover.consumeInput();
        // the game tick — or, on a server running a client's request, that request's number
        input.tick = mover.takeFrame(entity.tickCount);
        mover.solve(input, target);
    }
}

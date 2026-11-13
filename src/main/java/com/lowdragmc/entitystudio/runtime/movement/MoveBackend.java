package com.lowdragmc.entitystudio.runtime.movement;

import net.minecraft.world.entity.Entity;

/**
 * How a mover's ticks are driven — Unreal Mover 2.0's {@code BackendClass}. What one tick computes is the same in
 * every role; how ticks are managed over time differs:
 *
 * <ul>
 *   <li>server-authoritative: one tick arrives, one is simulated ({@link StandaloneBackend});
 *   <li>client-predicted: simulate now, keep inputs and states, and on a correction restore an old one and replay
 *       everything since ({@link ReplayBackend});
 *   <li>remote proxy: do not simulate; the answer arrives over the wire ({@link SimulatedBackend}).
 * </ul>
 *
 * <p>Not on {@link MovementComponent} because none of it is a property of what the mover is: an input history, a
 * snapshot ring and a replay loop would be a pile of {@code if (predicting)} on a class whose job is walking. Mover's
 * backends ({@code MoverStandaloneLiaison}, {@code MoverNetworkPredictionLiaison}) are the same seam.
 *
 * <p>A backend controls what happens once a tick is asked for, not who asks; that is
 * {@link MovementComponent#updateTick(float)}, which branches on the role.
 */
public interface MoveBackend {

    /** Namespaced id, for logging and for saying which driver a mover is under. */
    String id();

    /**
     * Advance {@code mover} by one tick. Called at most once per tick. The pieces a backend composes (sampling the
     * world, taking the intent, running the solver) are package-visible on {@link MovementComponent}, so a backend
     * never reimplements a tick, only decides how many happen and with which inputs.
     */
    void tick(MovementComponent mover, Entity entity);
}

package com.lowdragmc.entitystudio.runtime.movement;

import net.minecraft.world.entity.Entity;

/**
 * <b>How a mover's ticks are driven</b> — Unreal Mover 2.0's {@code BackendClass}.
 *
 * <p>What one tick computes and how those ticks are managed over time are different questions, and
 * the same mover has to answer the first identically while answering the second three different
 * ways:
 *
 * <ul>
 *   <li><b>Server-authoritative</b> — one tick arrives, one tick is simulated
 *       ({@link StandaloneBackend}).</li>
 *   <li><b>Client-predicted</b> — simulate immediately, keep the inputs and the states, and when a
 *       correction arrives restore an old one and replay everything since
 *       ({@link ReplayBackend}).</li>
 *   <li><b>Remote proxy</b> — do not simulate at all; the answer is arriving over the wire.</li>
 * </ul>
 *
 * <p>None of that is a property of <i>what this mover is</i>, which is why it is not on
 * {@link MovementComponent}: an input history, a snapshot ring and a replay loop would be three
 * fields and a pile of {@code if (predicting)} on a class whose job is walking. Mover makes even
 * "is this networked" a pluggable component for the same reason, and its backends
 * ({@code MoverStandaloneLiaison}, {@code MoverNetworkPredictionLiaison}) are exactly this seam.
 *
 * <p><b>What this does not solve:</b> which <i>caller</i> reaches {@code tickMovement()}. A mover
 * held directly by an entity and also mounted on a prefab tree has two callers, and that is still
 * decided by where it is attached rather than by a counter — see
 * {@link MovementComponent#updateTick()}. A backend controls what happens once asked, not who asks.
 */
public interface MoveBackend {

    /** Namespaced id, for logging and for saying which driver a mover is under. */
    String id();

    /**
     * Advance {@code mover} by one tick.
     *
     * <p>Called at most once per tick by whichever thing owns the mover. The pieces a backend
     * composes — sampling the world, taking the intent, running the solver — are package-visible on
     * {@link MovementComponent}, so a backend never reimplements a tick, only decides how many of
     * them happen and with which inputs.
     */
    void tick(MovementComponent mover, Entity entity);
}

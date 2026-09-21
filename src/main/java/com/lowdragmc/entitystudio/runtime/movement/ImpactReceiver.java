package com.lowdragmc.entitystudio.runtime.movement;

/**
 * <b>A component on the mover's tree that is told when the body is stopped by something</b> — the
 * script component that runs {@code On Movement Impact}, an addon that wants to play a thud.
 *
 * <p>Found on the tree each time one happens, the way {@code HitReceiver} is found when a window
 * opens. Impacts are rare enough — a walk across open ground produces none — that caching the walk
 * would be trading a real cost for an imagined one.
 */
public interface ImpactReceiver {

    void onMovementImpact(MovementImpact impact);
}

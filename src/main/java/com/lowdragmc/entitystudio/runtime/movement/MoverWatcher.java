package com.lowdragmc.entitystudio.runtime.movement;

import org.jetbrains.annotations.Nullable;

/**
 * A component that keeps something of its body's mover — told as the movers on the body change, so it can settle on
 * the one that describes the body again. Told rather than looking every tick, and neither side knows the other's kind:
 * the ability system mirrors the mover's tags this way without the mover knowing there is one.
 *
 * <p>The body is the mover's entity — every tree mounted on it — and, for a tree on no entity, the mover's own tree.
 * Only running watchers are told: by a mover as it starts or stops, and by the entity as a tree joins or leaves it — a
 * tree being dropped has already left its entity when its mover stops, so that mover can reach only its own tree.
 */
public interface MoverWatcher {

    /**
     * The movers on this body changed.
     *
     * @param leaving a mover stopping now, which no longer describes the body; null when none is
     */
    void moversChanged(@Nullable MovementComponent leaving);
}

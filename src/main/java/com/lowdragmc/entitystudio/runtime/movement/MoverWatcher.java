package com.lowdragmc.entitystudio.runtime.movement;

/**
 * A component that keeps something of its body's mover — told as a mover on the body starts or stops running, so it
 * can settle on the one that describes the body again. Told by the mover, so neither side has to look every tick and
 * neither knows the other's kind: the ability system mirrors the mover's tags this way without the mover knowing
 * there is one.
 *
 * <p>The body is the mover's entity — every tree mounted on it — and, for a tree on no entity, the mover's own tree.
 * Only running watchers are told.
 */
public interface MoverWatcher {

    /** {@code mover} has started running on this body. */
    void moverStarted(MovementComponent mover);

    /** {@code mover} has stopped running on this body; it no longer describes it. */
    void moverStopped(MovementComponent mover);
}

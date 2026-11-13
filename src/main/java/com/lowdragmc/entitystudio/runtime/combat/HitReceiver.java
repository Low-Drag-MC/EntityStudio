package com.lowdragmc.entitystudio.runtime.combat;

/**
 * Who runs an attack's actions ({@link AttackActions}) — after both sides of the hit have heard it (see
 * {@link HitEvents}). The attacker's ability system is the one: it applies the effects and sends the events. Found on
 * the attacking entity, whichever of its mounts carries it.
 *
 * <p>Not how to hear a hit. A graph or an addon that wants to know subscribes on the objects — {@code Body#onHit},
 * {@code Body#onTakeHit} and the volume's own — and those run first.
 */
public interface HitReceiver {
    void onHit(Hit hit);
}

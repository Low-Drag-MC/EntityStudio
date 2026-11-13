package com.lowdragmc.entitystudio.runtime.combat;

import net.neoforged.bus.api.Event;

/**
 * Every hit in the game, on the NeoForge bus — for an addon, a debug overlay or a test that wants all of them. One
 * hit's two sides subscribe on the objects instead ({@code ColliderComponent#onHit}/{@code #onTakeHit},
 * {@code Body#onHit}/{@code #onTakeHit}).
 *
 * <p>Posted after both sides were told and before the attack's own actions run ({@link HitEvents}); posted on both
 * logical sides, so a listener that does what the server owns checks {@link Hit#authority()}.
 */
public final class AttackHitEvent extends Event {

    private final Hit hit;

    public AttackHitEvent(Hit hit) {
        this.hit = hit;
    }

    public Hit hit() {
        return hit;
    }
}

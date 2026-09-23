package com.lowdragmc.entitystudio.runtime.collision;

/**
 * <b>A borrowed switch</b> — what {@link ColliderComponent#lease()} hands back (doc 41 §4.3).
 *
 * <p>While any lease on a volume is open the volume is on, unless somebody wrote its switch during
 * the lease; closing the last one leaves whatever the switch says. Closing twice is harmless, so a
 * lease can be kept in a field and closed from every exit path.
 */
public final class CollisionLease implements AutoCloseable {

    private ColliderComponent volume;

    CollisionLease(ColliderComponent volume) {
        this.volume = volume;
    }

    /** Whether this lease is still holding its volume on. */
    public boolean isOpen() {
        return volume != null;
    }

    @Override
    public void close() {
        ColliderComponent held = volume;
        if (held != null) {
            volume = null;
            held.returnLease();
        }
    }
}

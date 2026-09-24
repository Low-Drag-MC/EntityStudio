package com.lowdragmc.entitystudio.runtime.collision;

import net.neoforged.bus.api.Event;

/**
 * <b>Every overlap in the game, on the NeoForge bus</b> — for a debug overlay, an addon, anything
 * that wants all of them rather than one volume's or one entity's (those subscribe on the object:
 * {@link ColliderComponent#onBeginOverlap}, {@link Body#onBeginOverlap}).
 *
 * <p>Posted once per side told: a pair between two volumes is two volume-level events, one with each
 * volume first, and — when it is the first pair between the two entities — two entity-level ones
 * ({@link #isEntityLevel()}). Posted on <b>both</b> logical sides, as the overlaps themselves happen
 * on both; a listener that does what the server owns checks the side.
 */
public abstract class VolumeOverlapEvent extends Event {

    private final Overlap overlap;

    protected VolumeOverlapEvent(Overlap overlap) {
        this.overlap = overlap;
    }

    public Overlap overlap() {
        return overlap;
    }

    /** Whether this is Unreal's actor-level event rather than a component's. */
    public boolean isEntityLevel() {
        return overlap.entityLevel();
    }

    public static final class Begin extends VolumeOverlapEvent {
        public Begin(Overlap overlap) {
            super(overlap);
        }
    }

    public static final class End extends VolumeOverlapEvent {
        public End(Overlap overlap) {
            super(overlap);
        }
    }
}

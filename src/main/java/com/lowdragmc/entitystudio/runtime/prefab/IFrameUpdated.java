package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * A component that has something to do <b>per rendered frame</b>, as opposed to per tick.
 *
 * <p>A capability rather than a method on {@link ESComponent}, for the same reason drawing is
 * ({@code client/prefab/IPrefabDrawer}): the frame is not a concept both sides have. A dedicated
 * server ticks and never renders, so a base class with an {@code updateFrame} on it is a base class
 * that describes one side's clock to the other — and every component that did not need one carried
 * an empty override to say so.
 *
 * <p>What belongs here is work whose rate is the display's: pose evaluation, interpolation, anything
 * sampled at {@code partialTicks}. Work whose rate is the simulation's belongs in
 * {@link ESComponent#updateTick()}, which both sides run. Structure — a nested prefab expanding, a
 * reference resolving — is the simulation's, and putting it on the frame is how it comes to exist
 * only where somebody is looking.
 */
public interface IFrameUpdated {

    /**
     * @param partialTicks position between the last tick and the next, in [0, 1)
     */
    void updateFrame(float partialTicks);
}

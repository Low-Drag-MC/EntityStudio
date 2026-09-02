package com.lowdragmc.entitystudio.core.notify;

/**
 * Where {@code Clip.collectNotifies} puts what the playhead crossed.
 *
 * <p>An interface rather than a list so that the one implementation that matters —
 * {@link NotifyQueue}, which has to filter and attach the source's weight — can take the crossing
 * directly, with no intermediate object per event on a path that runs for every player of every
 * entity every frame.
 */
@FunctionalInterface
public interface NotifyCollector {

    /**
     * @param event      what crossed
     * @param atTime     the source's playhead after this update, normalised into the clip
     * @param reachedEnd for a state: the playhead reached the window's end this update. Always
     *                   {@code false} for a point
     */
    void accept(NotifyEvent event, float atTime, boolean reachedEnd);
}

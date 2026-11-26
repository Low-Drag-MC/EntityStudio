package com.lowdragmc.entitystudio.core.wind;

/**
 * Where to ask what the wind is at a point of a level: the level's wind sources, or none. Asked on the thread that owns
 * the level's frame (the render thread on a client), before the frame's work goes to the workers.
 */
@FunctionalInterface
public interface WindQuery {

    /** No sources: still air everywhere. */
    WindQuery NONE = (x, y, z, out) -> out.begin().finish();

    /**
     * The wind at a point, into {@code out}.
     *
     * @param x the point, blocks, the level's coordinates
     */
    void windAt(double x, double y, double z, WindSample out);
}

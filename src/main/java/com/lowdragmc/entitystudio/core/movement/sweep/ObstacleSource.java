package com.lowdragmc.entitystudio.core.movement.sweep;

/**
 * <b>Something else in a body's way</b> besides the boxes a {@link BoxList} holds — a physics mod's rigid bodies — swept
 * the way the boxes are ({@link BoxCast}): stopping where the box touches, touching no hit unless it moves in, one the box
 * starts inside told the least way out. Its normals are the surfaces' own ({@link SweepHit#exactNormal}), not a block
 * face's.
 *
 * <p>Relative to wherever the caller measures from, like the boxes.
 */
public interface ObstacleSource {

    /**
     * Sweeps {@code box} by {@code (dx, dy, dz)}: the first thing touched, or the one started deepest in.
     *
     * @param ignoreExits one the box starts inside and is moving out of is not met
     * @return whether anything was touched, {@code out} saying what
     */
    boolean sweep(OrientedBox box, double dx, double dy, double dz, boolean ignoreExits, SweepHit out);
}

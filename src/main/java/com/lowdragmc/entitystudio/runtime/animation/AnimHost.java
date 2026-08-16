package com.lowdragmc.entitystudio.runtime.animation;

import org.joml.Vector3f;

/**
 * What a running graph may ask about the thing it is animating.
 *
 * <p>An interface rather than the entity itself, for the same reason {@code AnimContext} is: the
 * graph should not be able to reach arbitrary game state, and the editor preview — which has no
 * entity at all — has to be able to stand in for one.
 *
 * <p>Deliberately raw. {@link #velocity()} is a vector, not a pre-flattened speed and a
 * pre-computed direction; working out which of those a particular character needs is the author's
 * job now, not a choice we make once for everybody.
 */
public interface AnimHost {

    /** Blocks per second, world space. */
    Vector3f velocity();

    /** Facing, in degrees, the same convention as the entity's own yaw. */
    float yaw();

    boolean grounded();

    Vector3f position();
}

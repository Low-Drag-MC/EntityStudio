package com.lowdragmc.entitystudio.client.fx.surface;

/** Takes a body's edges one by one; those of a body of too many faces are single places all over it instead. */
@FunctionalInterface
interface Edges {

    /** From {@code a} to {@code b}, which are the same for a single place. The edges of one face follow each other round. */
    void edge(float ax, float ay, float az, float bx, float by, float bz);
}

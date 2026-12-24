package com.lowdragmc.entitystudio.client.fx.surface;

import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** What can be seen of a body as it is drawn now, for particles to be born on. The client thread's. */
interface BodySurface {

    /** Square blocks of it that can be seen, all round; 0 while nothing of it is drawn. */
    float area();

    /** As {@link #area()}, but as much as it last was, or is likely to be, while nothing of it is drawn. */
    default float knownArea() {
        return area();
    }

    /** Hands over the edges round all of it that can be seen, measured from {@link #origin()}. */
    void edges(Edges to);

    /**
     * A place on it, each patch as likely as it is large.
     *
     * @param point  set to the place, measured from {@link #origin()}
     * @param normal set to the way it faces there, of length 1
     * @return false when it has none, or a few tries met only what cannot be seen
     */
    boolean sample(RandomSource random, Vector3f point, Vector3f normal);

    /** Where in the level {@link #sample}'s places are measured from. */
    Vec3 origin();

    /** The way the body faced as all this is measured, level and 1 long; null for as it does in this tick. */
    @Nullable
    default Vector3fc faced() {
        return null;
    }
}

package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.ik.IkMath;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.joml.Vector3f;

/**
 * Unreal's {@code FWarpingVectorValue} ({@code BoneControllerTypes.h:38-50}): a direction plus the
 * space it was authored in. A nested settings table, as its struct is a struct property.
 */
public final class WarpingVector {

    /** Unreal's {@code Mode}. */
    @Configurable(name = "es.warping_vector.mode", tips = "es.warping_vector.mode.tips")
    public WarpingVectorMode mode = WarpingVectorMode.ComponentSpace;

    /** Unreal's {@code Value}: the direction itself, normalised when read. */
    @Configurable(name = "es.warping_vector.vector", tips = "es.warping_vector.vector.tips")
    public Vector3f vector = new Vector3f(0f, 1f, 0f);

    public WarpingVector() {}

    public WarpingVector(WarpingVectorMode mode, float x, float y, float z) {
        this.mode = mode;
        this.vector.set(x, y, z);
    }

    /**
     * Unreal's {@code AsComponentSpaceDirection}: the authored direction brought into the rig's
     * space, unit length.
     *
     * @param componentToWorld the rig's transform, inverted for a direction authored in the world
     * @param ikFootRootCS     the IK foot root in the rig's space, for a direction relative to it
     * @param fallback         what to answer when the authored vector has no length
     */
    public Vector3f asComponentSpaceDirection(
            Trs componentToWorld, Trs ikFootRootCS, Vector3f fallback, Vector3f dest) {
        dest.set(vector);
        if (!IkMath.safeNormalize(dest)) {
            return dest.set(fallback);
        }
        switch (mode) {
            case WorldSpace -> componentToWorld.inverseTransformDirection(dest);
            case IkFootRootLocalSpace -> ikFootRootCS.transformDirection(dest);
            default -> {
                // already in the rig's space
            }
        }
        if (!IkMath.safeNormalize(dest)) {
            dest.set(fallback);
        }
        return dest;
    }
}

package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.ik.IkMath;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/**
 * Unreal's {@code FAxis} ({@code CommonAnimTypes.h:13-60}): a direction, and whether it is the
 * bone's own (rotated by the bone) or the rig's (taken as is). A nested settings table, as its
 * struct is a struct property.
 */
public final class AnimAxis {

    /** Unreal's {@code Axis}: the direction, normalised when read; a zero vector falls back to what the node defaults it to. */
    @Configurable(name = "es.anim_axis.axis", tips = "es.anim_axis.axis.tips")
    public Vector3f axis = new Vector3f(0f, 1f, 0f);

    /** Unreal's {@code bInLocalSpace}: on, the axis is the bone's own and turns with it; off, it is fixed in the rig's space. */
    @Configurable(name = "es.anim_axis.in_local_space", tips = "es.anim_axis.in_local_space.tips")
    public boolean inLocalSpace = true;

    public AnimAxis() {
    }

    public AnimAxis(float x, float y, float z) {
        axis.set(x, y, z);
    }

    /**
     * Unreal's {@code GetTransformedAxis}: the axis in component space — rotated by the bone's
     * component-space transform when it is the bone's own, else as authored. Unit length, or the
     * {@code fallback} when the authored axis has no length.
     */
    public Vector3f transformedAxis(Matrix4fc boneComponentSpace, Vector3f fallback, Vector3f dest) {
        dest.set(axis);
        if (!IkMath.safeNormalize(dest)) {
            dest.set(fallback);
        }
        if (inLocalSpace) {
            boneComponentSpace.transformDirection(dest);
            IkMath.safeNormalize(dest);
        }
        return dest;
    }
}

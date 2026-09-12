package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;

/**
 * EntityStudio-defined wire/variable types for the animation graph (design doc 06 §3.1).
 * Scalars (FLOAT/INT/BOOL) come from LDLib2's built-in TypeHandles; defined here are:
 * <ul>
 *   <li>{@code POSE_LOCAL} — local-space pose flow, thick white wire. No embedded constant
 *       (no accessor registered → no configurator/serialization path), value never exists at
 *       edit time. {@code POSE_COMPONENT} joins in v1b.</li>
 * </ul>
 */
public final class AnimTypeHandles {

    public static final TypeHandle POSE_LOCAL;
    /**
     * Three floats. Its own handle so a vector cannot be wired into a scalar pin by accident.
     *
     * <p>Forwards to {@link com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles#VECTOR}: the
     * Event Graph's nodes live in {@code runtime} and declare vector ports of their own, and
     * {@code runtime/**} may not reach into {@code gui/**}. One handle instance, two callers — two
     * handles with the same identification string would be two incompatible pin types that look
     * identical, which is the worst possible failure shape.
     */
    public static final TypeHandle VECTOR =
            com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles.VECTOR;
    /** State-machine transition wires (entry→state, state→state). Structure only, no value. */
    public static final TypeHandle TRANSITION;
    /**
     * A bone's name, as a node option — the bone field with the drag-and-drop. Forwards to
     * {@link com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles#BONE}, where it is
     * documented, for the same reason {@link #VECTOR} does.
     */
    public static final TypeHandle BONE =
            com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles.BONE;

    static {
        POSE_LOCAL = TypeHandleHelpers.customType(PoseFlow.class, "ES_POSE_LOCAL", "Pose");
        TypeHandleHelpers.setCustomColor(POSE_LOCAL, 0xFFF5F5F5);

        TRANSITION = TypeHandleHelpers.customType(TransitionFlow.class, "ES_TRANSITION", "Transition");
        TypeHandleHelpers.setCustomColor(TRANSITION, 0xFFE8D44D);
    }

    /** Class-load trigger for the static registrations. */
    public static void init() {
    }

    private AnimTypeHandles() {
    }
}

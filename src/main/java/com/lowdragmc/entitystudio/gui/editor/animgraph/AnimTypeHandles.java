package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;

/**
 * EntityStudio-defined wire / variable types for the animation graph (design doc 06 §3.1); scalars come from LDLib2's
 * built-in TypeHandles.
 */
public final class AnimTypeHandles {

    /**
     * Local-space pose flow, the thick white wire. No accessor registered, so no embedded constant, configurator or
     * serialization: a pose never exists at edit time.
     */
    public static final TypeHandle POSE_LOCAL;
    /**
     * Three floats. Its own handle so a vector cannot be wired into a scalar pin by accident.
     *
     * <p>Forwards to {@link com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles#VECTOR}: the Event Graph's nodes
     * live in {@code runtime} and declare vector ports of their own, and {@code runtime/**} may not reach into
     * {@code gui/**}. Two handles with the same identification string would be two incompatible pin types that look
     * identical.
     */
    public static final TypeHandle VECTOR = EsTypeHandles.VECTOR;
    /** State-machine transition wires (entry→state, state→state). Structure only, no value. */
    public static final TypeHandle TRANSITION;
    /**
     * A bone of the rig, as a node option — Unreal's {@code FBoneReference}: a property whose type says "this is a
     * bone", so the editor draws a bone picker and the compiler reads a bone. A
     * {@link com.lowdragmc.entitystudio.core.skeleton.BoneName}, not a String, for the same reason a component field is
     * one.
     *
     * <p>Options of this type declare {@code .withCodec(BoneName.CODEC)}: the toolkit persists an option through its
     * codec, and drops on save a value of a type it has no serializer for. A graph saved when the option was a String
     * does not open with its bones (the toolkit discards a constant whose saved type is not the port's); the example
     * assets are regenerated rather than accommodated.
     */
    public static final TypeHandle BONE;

    static {
        POSE_LOCAL = TypeHandleHelpers.customType(PoseFlow.class, "ES_POSE_LOCAL", "Pose");
        TypeHandleHelpers.setCustomColor(POSE_LOCAL, 0xFFF5F5F5);

        TRANSITION = TypeHandleHelpers.customType(TransitionFlow.class, "ES_TRANSITION", "Transition");
        TypeHandleHelpers.setCustomColor(TRANSITION, 0xFFE8D44D);

        BONE = TypeHandleHelpers.customType(BoneName.class, "ES_BONE", "Bone");
        TypeHandleHelpers.setCustomDefaultValue(BONE, () -> BoneName.EMPTY);
    }

    /** Class-load trigger for the static registrations. */
    public static void init() {}

    private AnimTypeHandles() {}
}

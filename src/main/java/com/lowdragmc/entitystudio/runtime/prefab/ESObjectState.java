package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;

/**
 * What an object whose Replicates is on sends ({@link ESObject#isReplicated()}): whether it is on, whether it is shown,
 * how far away it is seen, its local position, rotation and scale, and what it is attached to in another mount —
 * Unreal's scene component replicating {@code bVisible}, its relative transform and its attachment.
 *
 * <p>A component only to the wire, which addresses slots and nothing else. It is in no object's component list, so
 * nothing that walks components — ticking, drawing, the Inspector, saving the prefab — meets it.
 *
 * <p>Position and scale at 1/1024 of a block, the rotation in four bytes, each compared as sent: a change smaller than
 * that sends nothing, and an object that does not move costs nothing but the sync's spot-check, since only a setter
 * marks it.
 */
public final class ESObjectState extends ESComponent {

    public static final String TYPE = "object_state";

    /**
     * A millimetre, near enough, and a thousandth of the size; a position within a prefab is a byte or two per axis.
     */
    private static final float QUANTUM = 1024f;

    ESObjectState(ESObject object) {
        setOwner(object);
    }

    @Override
    public String type() {
        return TYPE;
    }

    /** The object's switch is the one sent, not this slot's own. */
    @Override
    boolean hasSwitch() {
        return false;
    }

    /**
     * The transform's vectors are live and may be written in place, by contract ({@link ESTransform#localPosition()});
     * such a write is caught by the sync's periodic look rather than reported as a missing call.
     */
    @Override
    public boolean declaresEveryStateChange() {
        return false;
    }

    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        builder.as(ESObjectState.class)
                .bool("enabled", ESStateField.NET, s -> s.owner.isEnabled(), (s, v) -> s.owner.setEnabled(v))
                .bool("visible", ESStateField.NET, s -> s.owner.isVisible(), (s, v) -> s.owner.setVisible(v))
                .f32(
                        "visibleDistance",
                        ESStateField.NET,
                        s -> s.owner.visibleDistance(),
                        (s, v) -> s.owner.setVisibleDistance(v))
                .vec3q(
                        "position",
                        ESStateField.NET,
                        QUANTUM,
                        s -> s.owner.transform().localPosition(),
                        (s, x, y, z) -> s.owner.transform().localPosition(x, y, z))
                .rotation("rotation", ESStateField.NET, s -> s.owner.transform().localRotation(), (s, v) -> s.owner
                        .transform()
                        .localRotation(v))
                .vec3q(
                        "scale",
                        ESStateField.NET,
                        QUANTUM,
                        s -> s.owner.transform().localScale(),
                        (s, x, y, z) -> s.owner.transform().localScale(x, y, z))
                // what it is attached to, Unreal's AttachParent and AttachSocketName; the offset is the transform above
                .utf(
                        "attachMount",
                        ESStateField.NET,
                        s -> s.owner.attachedMount(),
                        (s, v) -> s.owner.setAttachment(v, s.owner.attachedObjectName()))
                .utf(
                        "attachObject",
                        ESStateField.NET,
                        s -> s.owner.attachedObjectName(),
                        (s, v) -> s.owner.setAttachment(s.owner.attachedMount(), v));
    }
}

package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import org.joml.Vector3f;

/**
 * A control: what an animator drags and a script sets.
 *
 * <p>Three frames stacked: its parents place its <em>offset</em> (where the control rests, so that a value of
 * nothing leaves it there), the offset places the control itself, whose local transform <em>is</em> its value, and
 * the control places its <em>shape</em> (what is drawn and picked, which can sit apart from the control).
 *
 * @implNote Unreal's {@code FRigControlElement}: {@code Global = Value · Offset · Parents} and
 *     {@code ShapeGlobal = ShapeLocal · Global}.
 */
public final class RigControlElement extends RigMultiParentElement {

    final RigControlSettings settings = new RigControlSettings();
    /** Where the offset's and the shape's four transforms are in the hierarchy's arrays. */
    int offsetSlot = -1;

    int shapeSlot = -1;
    /**
     * The value's Euler angles as last set, which a quaternion cannot hold: a control wound to 370° reads back as
     * 370°. Kept for the kinds that have a rotation.
     */
    final Vector3f preferredEuler = new Vector3f();

    final Vector3f initialPreferredEuler = new Vector3f();

    RigControlElement(RigElementKey key) {
        super(key);
    }

    /** The control's settings. Read only: change them through {@link RigHierarchy#setControlSettings}. */
    public RigControlSettings settings() {
        return settings;
    }

    public boolean isAnimationChannel() {
        return settings.animationType == RigControlAnimationType.ANIMATION_CHANNEL;
    }

    /** What it is called where controls are listed. */
    public String displayName() {
        return settings.displayName.isEmpty() ? name() : settings.displayName;
    }
}

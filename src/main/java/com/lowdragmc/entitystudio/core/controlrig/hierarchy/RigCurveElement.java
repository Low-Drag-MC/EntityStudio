package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

/**
 * A curve: one named number, read from the incoming animation's curves and written back to them.
 *
 * <p>Whether it has a value at all is part of it: a curve nothing set this frame is not sent on, so a rig that
 * touches one curve does not overwrite every other with zero.
 *
 * @implNote Unreal's {@code FRigCurveElement}.
 */
public final class RigCurveElement extends RigElement {

    float value;
    boolean valueSet;

    RigCurveElement(RigElementKey key) {
        super(key);
    }
}

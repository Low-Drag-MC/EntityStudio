package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.rigvm.RigType;

/**
 * The value types a rig adds to the graph's own ({@link RigType}): the ones that are about a hierarchy, which the
 * graph executor knows nothing of.
 */
public final class ControlRigTypes {

    private ControlRigTypes() {}

    /** The name of an element. No element named nothing exists, so the default finds none. */
    public static final RigType<RigElementKey> ELEMENT_KEY =
            RigType.immutable("rig_element_key", RigElementKey.class, RigElementKey.bone(""));
}

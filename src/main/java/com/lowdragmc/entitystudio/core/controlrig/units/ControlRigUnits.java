package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.rigvm.RigUnits;
import com.lowdragmc.entitystudio.core.rigvm.units.RigCoreUnits;

/**
 * The nodes a rig's graph has besides the ones every graph has: the ones that read and write the rig's elements,
 * ask the rig things, and solve.
 */
public final class ControlRigUnits {

    private ControlRigUnits() {}

    private static boolean registered;

    /** Registers them, once. A rig definition does this before it compiles its graph. */
    public static synchronized void ensureRegistered() {
        if (registered) {
            return;
        }
        registered = true;
        RigCoreUnits.ensureRegistered();
        RigUnits.register(RigHierarchyUnits.class);
        RigUnits.register(RigItemUnits.class);
        RigUnits.register(RigMetadataUnits.class);
        RigMetadataUnits.register();
        RigUnits.register(RigControlUnits.class);
        RigControlUnits.register();
        RigUnits.register(RigControlSettingsUnits.class);
        RigControlSettingsUnits.register();
        RigUnits.register(RigDynamicHierarchyUnits.class);
        RigDynamicHierarchyUnits.register();
        RigUnits.register(RigConstraintUnits.class);
        RigUnits.register(RigIkUnits.class);
        RigUnits.register(RigMultiFabrikUnits.class);
        RigUnits.register(RigSpringIkUnits.class);
        RigUnits.register(RigFullBodyIkUnits.class);
        RigUnits.register(RigPoseReaderUnits.class);
        RigUnits.register(RigHarmonicsUnits.class);
        RigUnits.register(RigPoseUnits.class);
        RigUnits.register(RigDebugUnits.class);
        RigDebugUnits.register();
        RigUnits.register(RigSolveUnits.class);
        RigUnits.register(com.lowdragmc.entitystudio.core.controlrig.locomotion.RigWalkUnits.class);
    }
}

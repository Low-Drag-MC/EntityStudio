package com.lowdragmc.entitystudio.core.physics;

/** UE's {@code EAngularDriveMode}. */
public enum AngularDriveMode {
    /** One drive along the shortest turn. Drives nothing while any angle is locked (UE). */
    SLERP,
    /** A twist drive and a swing drive. */
    TWIST_AND_SWING
}

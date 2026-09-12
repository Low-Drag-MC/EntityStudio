package com.lowdragmc.entitystudio.core.animdynamics;

/**
 * How a body's rotation away from the animation is limited — Unreal's
 * {@code AnimPhysAngularConstraintType}.
 */
public enum AnimPhysAngularConstraintType {
    /**
     * A range per axis — swing on the two axes across the twist axis, and the twist itself — out of
     * {@code AngularLimitsMin/Max}. Unreal's default, and the one that can say "sideways yes, up and
     * down a little, spin never".
     */
    Angular,
    /** One symmetric cone about the bone's own direction, of {@code ConeAngle} degrees. */
    Cone
}

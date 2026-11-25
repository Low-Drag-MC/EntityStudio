package com.lowdragmc.entitystudio.core.cloth;

/**
 * What a painted mask drives — UE's {@code EChaosWeightMapTarget} without {@code None}. Every mask holds 0..1 per
 * welded particle and the parameter it targets turns it into a value with its Low/High pair (design doc 72 §4.5), the
 * distances included: UE's first generation painted centimetres into the distance maps instead.
 *
 * <p>Stored by name, so reordering never reinterprets a file.
 */
public enum ClothTarget {
    MAX_DISTANCE,
    BACKSTOP_DISTANCE,
    BACKSTOP_RADIUS,
    ANIM_DRIVE_STIFFNESS,
    ANIM_DRIVE_DAMPING,
    TETHER_STIFFNESS,
    TETHER_SCALE,
    DRAG,
    LIFT,
    EDGE_STIFFNESS,
    BENDING_STIFFNESS,
    AREA_STIFFNESS,
    BUCKLING_STIFFNESS,
    PRESSURE,
    FLATNESS_RATIO,
    OUTER_DRAG,
    OUTER_LIFT,
    /**
     * Picks the tether anchors in place of Max Distance: a particle painted below 0.1 is one (UE's
     * {@code TetherEndsMask}, compared against its kinematic threshold as a raw mask value).
     */
    TETHER_ENDS;

    private static final ClothTarget[] VALUES = values();

    public static ClothTarget byName(String name, ClothTarget fallback) {
        for (ClothTarget target : VALUES) {
            if (target.name().equals(name)) {
                return target;
            }
        }
        return fallback;
    }
}

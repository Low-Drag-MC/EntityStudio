package com.lowdragmc.entitystudio.core.physics;

/** The shape a constraint's two swing limits make when both are limited (doc 56 §17.2). */
public enum SwingShape {
    /** An elliptical cone: diagonally no further than the ellipse through both limits. */
    ELLIPSE,
    /** Each swing on its own: diagonally both limits at once (UE's default solver; its editor draws the ellipse). */
    PYRAMID
}

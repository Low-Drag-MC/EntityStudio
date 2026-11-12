package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.SwingShape;

/**
 * <b>A joint's angular limits said the way an author thinks of them</b> (doc 56 §17.2, beyond UE — VRChat PhysBones' and
 * VRM's limit types): a cone of one angle, a hinge from one angle to another, a patch of the sphere so wide and so high, or
 * UE's three angles each on its own. Only a way of writing: what is stored is always swing 1, swing 2 and the twist.
 */
public enum LimitWording {
    /** Both swings the same angle, round: hair, a tail, a pendant */
    CONE,
    /** Turning one way about one axis, from one angle to another: a knee, an elbow, a door */
    HINGE,
    /** As far left and right as one angle, up and down as another: an ear, a skirt's panel */
    PATCH,
    /** UE's swing 1, swing 2 and twist, each on its own */
    THREE_ANGLES;

    /** The way the settings read as they stand; {@link #THREE_ANGLES} when none of the others says them. */
    public static LimitWording of(ConstraintProfile p) {
        boolean swingsLimited = p.swing1Motion == JointMotion.LIMITED && p.swing2Motion == JointMotion.LIMITED;
        if (swingsLimited && p.swingShape == SwingShape.ELLIPSE && p.swing1Limit == p.swing2Limit) {
            return CONE;
        }
        if (p.swing1Motion == JointMotion.LOCKED
                && p.swing2Motion == JointMotion.LOCKED
                && p.twistMotion == JointMotion.LIMITED) {
            return HINGE;
        }
        if (swingsLimited && p.swingShape == SwingShape.PYRAMID) {
            return PATCH;
        }
        return THREE_ANGLES;
    }

    /**
     * The settings rewritten this way, keeping what can be kept: a cone takes the wider swing, a hinge the twist range it had,
     * a patch the two swings it had. The three angles change nothing — it is only the rows shown.
     */
    public void applyTo(ConstraintProfile p) {
        switch (this) {
            case CONE -> {
                float angle = Math.max(limitOr(p.swing1Motion, p.swing1Limit), limitOr(p.swing2Motion, p.swing2Limit));
                p.swing1Motion = JointMotion.LIMITED;
                p.swing2Motion = JointMotion.LIMITED;
                p.swing1Limit = angle;
                p.swing2Limit = angle;
                p.swingShape = SwingShape.ELLIPSE;
            }
            case HINGE -> {
                p.swing1Motion = JointMotion.LOCKED;
                p.swing2Motion = JointMotion.LOCKED;
                p.twistMotion = JointMotion.LIMITED;
            }
            case PATCH -> {
                p.swing1Limit = limitOr(p.swing1Motion, p.swing1Limit);
                p.swing2Limit = limitOr(p.swing2Motion, p.swing2Limit);
                p.swing1Motion = JointMotion.LIMITED;
                p.swing2Motion = JointMotion.LIMITED;
                p.swingShape = SwingShape.PYRAMID;
            }
            case THREE_ANGLES -> {}
        }
    }

    /** A swing's limit as a limited one would have it: its own when limited, UE's 45° when it was free or locked. */
    private static float limitOr(JointMotion motion, float limit) {
        return motion == JointMotion.LIMITED ? limit : 45;
    }
}

package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointAngles;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.SwingShape;
import java.util.ArrayList;
import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Where a constraint's limits lie</b>, in its parent frame — what the viewport draws. Worked out the way the joint measures
 * ({@link JointAngles}, MineBox3D's {@code b3GetConstraintAngles}): a swing is a turn whose rotation vector's z and y parts
 * are swing 1 and swing 2, so the cone's rim is the swing limit's boundary on that vector, turned onto the twist axis (x).
 * What is drawn is what the joint holds — an ellipse there, a rectangle for the pyramid or when the other swing is locked,
 * and a band when the other swing is free (UE draws its ellipse over a solver that holds a pyramid).
 */
final class ConstraintShapes {

    private ConstraintShapes() {}

    /** One angle's reach, radians: a free one goes all the way round (UE's {@code HelpBuildAngle}), a locked one nowhere. */
    static float reach(JointMotion motion, float degrees) {
        return switch (motion) {
            case FREE -> (float) Math.PI;
            case LOCKED -> 0;
            case LIMITED -> (float) Math.toRadians(Math.max(0, Math.min(180, degrees)));
        };
    }

    /** Both swings free: the child's axis may point anywhere — UE draws a sphere. */
    static boolean swingFree(ConstraintProfile p) {
        return p.swing1Motion == JointMotion.FREE && p.swing2Motion == JointMotion.FREE;
    }

    /** Both swings locked: the axis cannot leave its rest — nothing to draw. */
    static boolean swingLocked(ConstraintProfile p) {
        return p.swing1Motion == JointMotion.LOCKED && p.swing2Motion == JointMotion.LOCKED;
    }

    /** Whether the two swings bound each other as an ellipse: both limited, the ellipse chosen (doc 56 §17.2). */
    static boolean elliptical(ConstraintProfile p) {
        return p.swing1Motion == JointMotion.LIMITED
                && p.swing2Motion == JointMotion.LIMITED
                && p.swingShape == SwingShape.ELLIPSE;
    }

    /**
     * A limited swing whose partner is free, held as MineBox3D holds it ({@code b3GetDualConeAngle}): by how far the child's
     * x leans out of the free swing's plane — toward y for swing 1, toward z for swing 2. That swing, 1 or 2; else 0.
     */
    static int band(ConstraintProfile p) {
        if (p.swing1Motion == JointMotion.LIMITED && p.swing2Motion == JointMotion.FREE) {
            return 1;
        }
        return p.swing2Motion == JointMotion.LIMITED && p.swing1Motion == JointMotion.FREE ? 2 : 0;
    }

    /** The lean a band measures for the child's x, {@code x} in the parent frame, radians. */
    static float lean(int band, Vector3f x) {
        return (float) Math.asin(Math.max(-1, Math.min(1, band == 1 ? x.y : x.z)));
    }

    /**
     * The swing limit's rims, as {@link #swingRim}: one loop, or for a band ({@link #band}) its two edges — the circles
     * leaning that far either way, all round the free swing.
     */
    static List<List<Vector3f>> swingRims(ConstraintProfile p, int segments) {
        int band = band(p);
        if (band == 0) {
            List<Vector3f> rim = swingRim(p, segments);
            return rim.isEmpty() ? List.of() : List.of(rim);
        }
        float a = reach(JointMotion.LIMITED, band == 1 ? p.swing1Limit : p.swing2Limit);
        float out = (float) Math.cos(a);
        List<List<Vector3f>> rims = new ArrayList<>();
        for (int side = -1; side <= 1; side += 2) {
            float up = side * (float) Math.sin(a);
            List<Vector3f> rim = new ArrayList<>();
            for (int i = 0; i <= segments; i++) {
                double t = 2 * Math.PI * i / segments;
                float c = (float) (out * Math.cos(t)), s = (float) (out * Math.sin(t));
                rim.add(band == 1 ? new Vector3f(c, up, s) : new Vector3f(c, s, up));
            }
            rims.add(rim);
        }
        return rims;
    }

    /** Where the twist axis points after the swing {@code (swing1, swing2)}, radians — a unit vector in the parent frame. */
    static Vector3f direction(float swing1, float swing2) {
        float angle = (float) Math.sqrt(swing1 * swing1 + swing2 * swing2);
        if (angle < 1e-7f) {
            return new Vector3f(1, 0, 0);
        }
        return new Quaternionf()
                .rotationAxis(angle, 0, swing2 / angle, swing1 / angle)
                .transform(new Vector3f(1, 0, 0));
    }

    /**
     * The swing limit's rim, unit directions in the parent frame, {@code segments + 1} of them closing the loop: the ellipse
     * {@code (s1/a1)² + (s2/a2)² = 1}, or the rectangle {@code |s1| = a1 or |s2| = a2} walked round. Empty when both swings
     * are free (a sphere) or both locked.
     */
    static List<Vector3f> swingRim(ConstraintProfile p, int segments) {
        List<Vector3f> rim = new ArrayList<>();
        if (swingFree(p) || swingLocked(p)) {
            return rim;
        }
        float a1 = reach(p.swing1Motion, p.swing1Limit), a2 = reach(p.swing2Motion, p.swing2Limit);
        if (elliptical(p)) {
            for (int i = 0; i <= segments; i++) {
                double t = 2 * Math.PI * i / segments;
                rim.add(direction((float) (a1 * Math.cos(t)), (float) (a2 * Math.sin(t))));
            }
            return rim;
        }
        // the rectangle's perimeter from (a1, 0) round the way the ellipse goes, evenly by length
        float[][] corners = {{a1, 0}, {a1, a2}, {-a1, a2}, {-a1, -a2}, {a1, -a2}, {a1, 0}};
        float perimeter = 0;
        for (int c = 0; c + 1 < corners.length; c++) {
            perimeter += Math.hypot(corners[c + 1][0] - corners[c][0], corners[c + 1][1] - corners[c][1]);
        }
        for (int i = 0; i <= segments; i++) {
            float along = perimeter * i / segments;
            int c = 0;
            float side = (float) Math.hypot(corners[1][0] - corners[0][0], corners[1][1] - corners[0][1]);
            while (c < corners.length - 2 && along > side) {
                along -= side;
                c++;
                side = (float) Math.hypot(corners[c + 1][0] - corners[c][0], corners[c + 1][1] - corners[c][1]);
            }
            float t = side <= 0 ? 0 : Math.min(1, along / side);
            float s1 = corners[c][0] + (corners[c + 1][0] - corners[c][0]) * t;
            float s2 = corners[c][1] + (corners[c + 1][1] - corners[c][1]) * t;
            rim.add(direction(s1, s2));
        }
        return rim;
    }

    /**
     * The twist's range as a fan in the parent frame's yz plane, unit vectors from the lower limit to the upper (ours need
     * not be even about zero: UE's is ±one angle), {@code segments + 1} of them; all the way round when free, empty when
     * locked. Positive twist turns y toward z, as {@link JointAngles} counts it.
     */
    static List<Vector3f> twistArc(ConstraintProfile p, int segments) {
        List<Vector3f> arc = new ArrayList<>();
        if (p.twistMotion == JointMotion.LOCKED) {
            return arc;
        }
        float lower, upper;
        if (p.twistMotion == JointMotion.FREE) {
            lower = (float) -Math.PI;
            upper = (float) Math.PI;
        } else {
            lower = (float) Math.toRadians(Math.min(p.lowerTwistLimit, p.upperTwistLimit));
            upper = (float) Math.toRadians(Math.max(p.lowerTwistLimit, p.upperTwistLimit));
        }
        for (int i = 0; i <= segments; i++) {
            float angle = lower + (upper - lower) * i / segments;
            arc.add(new Vector3f(0, (float) Math.cos(angle), (float) Math.sin(angle)));
        }
        return arc;
    }

    /** Whether the swing is past a limited swing's limit — what UE marks on the swing's arrow. */
    static boolean swingPast(ConstraintProfile p, JointAngles angles) {
        int band = band(p);
        if (band != 0) {
            float a = reach(JointMotion.LIMITED, band == 1 ? p.swing1Limit : p.swing2Limit);
            return Math.abs(lean(band, direction(angles.swing1, angles.swing2))) > a + 1e-4f;
        }
        float a1 = reach(p.swing1Motion, p.swing1Limit), a2 = reach(p.swing2Motion, p.swing2Limit);
        if (elliptical(p)) {
            if (a1 <= 0 || a2 <= 0) {
                return Math.abs(angles.swing1) > 1e-4f || Math.abs(angles.swing2) > 1e-4f;
            }
            float u = angles.swing1 / a1, v = angles.swing2 / a2;
            return u * u + v * v > 1 + 1e-4f;
        }
        return p.swing1Motion == JointMotion.LIMITED && Math.abs(angles.swing1) > a1 + 1e-4f
                || p.swing2Motion == JointMotion.LIMITED && Math.abs(angles.swing2) > a2 + 1e-4f;
    }

    /** Whether a limited twist is outside its range. */
    static boolean twistPast(ConstraintProfile p, JointAngles angles) {
        if (p.twistMotion != JointMotion.LIMITED) {
            return false;
        }
        float lower = (float) Math.toRadians(Math.min(p.lowerTwistLimit, p.upperTwistLimit));
        float upper = (float) Math.toRadians(Math.max(p.lowerTwistLimit, p.upperTwistLimit));
        return angles.twist < lower - 1e-4f || angles.twist > upper + 1e-4f;
    }
}

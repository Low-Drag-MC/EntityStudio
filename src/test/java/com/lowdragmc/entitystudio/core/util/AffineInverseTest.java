package com.lowdragmc.entitystudio.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** A bone's inverse stays finite when the bone is scaled to nothing, and is JOML's own when it is not. */
class AffineInverseTest {

    private static final Quaternionf TURN = new Quaternionf().rotationAxis(0.7f, new Vector3f(1, 2, 3).normalize());

    @Test
    void aWholeMatrixIsJomlsInverseExactly() {
        Matrix4f m = new Matrix4f().translation(1, 2, 3).rotate(TURN).scale(2, 0.5f, 3);
        assertEquals(m.invertAffine(new Matrix4f()), AffineInverse.of(m, new Matrix4f()));
        Matrix4d d = new Matrix4d(m);
        assertEquals(d.invertAffine(new Matrix4d()), AffineInverse.of(d, new Matrix4d()));
    }

    @Test
    void invertingInPlaceReadsBeforeItWrites() {
        Matrix4f m = new Matrix4f().translation(1, 2, 3).rotate(TURN).scale(0, 2, 2);
        Matrix4f expected = AffineInverse.of(m, new Matrix4f());
        assertEquals(expected, AffineInverse.invert(new Matrix4f(m)));
        Matrix4d d = new Matrix4d(m);
        assertEquals(AffineInverse.of(d, new Matrix4d()), AffineInverse.invert(new Matrix4d(d)));
    }

    @Test
    void scaledToNothingIsFinite() {
        // what the snow sword's special leaves on every bone, where JOML's answer is NaN
        Matrix4f m = new Matrix4f().translation(1, 2, 3).rotate(TURN).scale(0);
        assertTrue(!m.invertAffine(new Matrix4f()).isFinite());
        Matrix4f inverse = AffineInverse.of(m, new Matrix4f());
        assertTrue(inverse.isFinite(), inverse.toString());
        // what was under it is under nothing: every point comes to the bone's own origin
        assertEquals(0, inverse.transformPosition(new Vector3f(5, -1, 2)).length(), 1e-6f);
        assertTrue(AffineInverse.of(new Matrix4d(m), new Matrix4d()).isFinite());
    }

    /**
     * A child turned under a parent scaled to 0 along one axis: all three of its axes have length, yet they lie in a
     * plane — the case a length test alone let through to JOML's NaN.
     */
    @Test
    void axesFlattenedIntoAPlaneAreFinite() {
        Matrix4f parent = new Matrix4f().scaling(1, 0, 1);
        Matrix4f child = parent.mul(new Matrix4f().rotationZ((float) Math.toRadians(45)), new Matrix4f());
        assertTrue(!Rotations.whole(child));
        assertTrue(!child.invertAffine(new Matrix4f()).isFinite());
        Matrix4f inverse = AffineInverse.of(child, new Matrix4f());
        assertTrue(inverse.isFinite(), inverse.toString());
        // what lies in the plane comes back through it: the inverse undoes the child there
        Vector3f inPlane = new Vector3f(0.3f, 0f, -0.4f);
        Vector3f round = child.transformPosition(inverse.transformPosition(new Vector3f(inPlane)));
        assertEquals(0, round.distance(inPlane), 1e-5f, round.toString());
        Quaternionf turn = Rotations.of(child, new Quaternionf());
        assertEquals(1, turn.lengthSquared(), 1e-5f, turn.toString());
    }

    /** A matrix already NaN is someone else's bug: it stays NaN, for the checks that look for it. */
    @Test
    void nanStaysNan() {
        Matrix4f m = new Matrix4f().m00(Float.NaN);
        assertTrue(!AffineInverse.of(m, new Matrix4f()).isFinite());
        assertTrue(Float.isNaN(Rotations.of(m, new Quaternionf()).w));
    }

    @Test
    void oneAxisScaledAwayKeepsTheOthers() {
        // flattened along its own X: a point along its Y comes back to its Y, one along its X to nothing
        Matrix4f m = new Matrix4f().translation(1, 2, 3).rotate(TURN).scale(0, 2, 2);
        Matrix4f inverse = AffineInverse.of(m, new Matrix4f());
        assertTrue(inverse.isFinite(), inverse.toString());
        Vector3f alongY = m.transformPosition(new Vector3f(0, 0.75f, 0));
        Vector3f back = inverse.transformPosition(alongY);
        assertEquals(0, back.distance(new Vector3f(0, 0.75f, 0)), 1e-5f, back.toString());
        Vector3f off = new Vector3f(1, 2, 3).add(TURN.transform(new Vector3f(1, 0, 0)));
        assertEquals(0, inverse.transformPosition(off).x, 1e-5f);
    }
}

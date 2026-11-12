package com.lowdragmc.entitystudio.core.ik;

import static org.junit.jupiter.api.Assertions.*;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** {@link Trs} against the matrices it stands in for, and {@link Plane3}'s three questions. */
class TrsPlaneTest {

    private static final float EPS = 1e-4f;

    private static Trs sample(float tx, float ty, float tz, float yaw, float scale) {
        Trs t = new Trs();
        t.translation.set(tx, ty, tz);
        t.rotation.rotateY((float) Math.toRadians(yaw));
        t.scale.set(scale, scale, scale);
        return t;
    }

    @Test
    void compositionMatchesTheMatrixProductAndBAppliesFirst() {
        Trs a = sample(1f, 2f, 3f, 30f, 2f);
        Trs b = sample(-0.5f, 0.25f, 1f, -70f, 0.5f);
        Matrix4f expected = a.toMatrix(new Matrix4f()).mul(b.toMatrix(new Matrix4f()));
        Matrix4f actual = new Trs().mul(a, b).toMatrix(new Matrix4f());
        Vector3f p = new Vector3f(0.3f, -0.2f, 0.9f);
        assertVector(expected.transformPosition(new Vector3f(p)), actual.transformPosition(new Vector3f(p)));
        // and in place, with this as either argument
        Vector3f viaMatrix = expected.transformPosition(new Vector3f(p));
        Trs inPlace = new Trs().set(a);
        inPlace.mul(inPlace, b);
        assertVector(viaMatrix, inPlace.transformPosition(new Vector3f(p)));
        Trs inPlaceB = new Trs().set(b);
        inPlaceB.mul(a, inPlaceB);
        assertVector(viaMatrix, inPlaceB.transformPosition(new Vector3f(p)));
    }

    /**
     * ⚠️ Unreal's inverse scales before it rotates:
     * {@code InvTranslation = InvRotation * (InvScale3D * -Translation)}
     * ({@code TransformNonVectorized.h:309}). Only a <b>non-uniform</b> scale can tell that apart
     * from rotating first, and every rig in this project is uniformly scaled — so without this test
     * the order is free. What it pins is Unreal's answer, which under a rotated non-uniform scale is
     * not the exact inverse; Unreal's own composition has the same gap, and {@link Trs#invert} says
     * why it is copied rather than corrected.
     */
    @Test
    void theInverseScalesBeforeItRotates() {
        Trs a = new Trs();
        a.translation.set(1f, 0f, 0f);
        a.rotation.rotationZ((float) Math.toRadians(90));
        a.scale.set(2f, 1f, 1f);
        Trs inverse = new Trs().invert(a);
        // -T scaled by (1/2, 1, 1) is (-0.5, 0, 0), turned back by -90° about z: (0, 0.5, 0).
        // Rotating first would have given (0, 1, 0) — the same number the old order produced.
        assertVector(new Vector3f(0f, 0.5f, 0f), inverse.translation);
    }

    @Test
    void theInverseUndoesAndRelativeRecoversTheChild() {
        Trs a = sample(1f, 2f, 3f, 30f, 2f);
        Trs inverse = new Trs().invert(a);
        Vector3f p = new Vector3f(0.3f, -0.2f, 0.9f);
        Vector3f there = a.transformPosition(new Vector3f(p));
        assertVector(p, inverse.transformPosition(new Vector3f(there)));
        assertVector(p, a.inverseTransformPosition(new Vector3f(there)));
        Trs child = sample(0.1f, 0.2f, 0.3f, 10f, 1f);
        Trs relative = new Trs().relative(child, a, new Trs());
        Trs back = new Trs().mul(a, relative);
        assertVector(child.translation, back.translation);
        assertEquals(1f, Math.abs(child.rotation.dot(back.rotation)), EPS);
    }

    @Test
    void blendCopiesAtTheEndsAndMeetsHalfway() {
        Trs a = sample(0f, 0f, 0f, 0f, 1f);
        Trs b = sample(2f, 0f, 0f, 90f, 3f);
        assertVector(a.translation, new Trs().blend(a, b, 0f).translation);
        assertVector(b.translation, new Trs().blend(a, b, 1f).translation);
        Trs half = new Trs().blend(a, b, 0.5f);
        assertVector(new Vector3f(1f, 0f, 0f), half.translation);
        assertEquals(2f, half.scale.x, EPS);
        Vector3f turned = half.rotation.transform(new Vector3f(1f, 0f, 0f));
        assertEquals(45f, Math.toDegrees(Math.atan2(-turned.z, turned.x)), 0.5f, "halfway round: " + turned);
        // in place, with this as the second argument
        Trs inPlace = new Trs().set(b);
        inPlace.blend(a, inPlace, 0.5f);
        assertVector(half.translation, inPlace.translation);
    }

    @Test
    void aPlaneAnswersWhereALineMeetsItAndHowFarAPointIsAlongADirection() {
        Plane3 plane = new Plane3().set(new Vector3f(0f, 0.5f, 0f), new Vector3f(0f, 1f, 0f));
        Vector3f hit = plane.intersect(new Vector3f(3f, 2f, 1f), new Vector3f(0f, -1f, 0f), new Vector3f());
        assertVector(new Vector3f(3f, 0.5f, 1f), hit);
        assertEquals(
                1.5f,
                plane.distanceAlong(new Vector3f(3f, 2f, 1f), new Vector3f(0f, -1f, 0f)),
                EPS,
                "above the plane, approaching downwards: positive");
        assertEquals(
                -0.5f,
                plane.distanceAlong(new Vector3f(3f, 0f, 1f), new Vector3f(0f, -1f, 0f)),
                EPS,
                "below it: negative");
        assertEquals(
                0f,
                plane.distanceAlong(new Vector3f(3f, 2f, 1f), new Vector3f(1f, 0f, 0f)),
                EPS,
                "a direction in the plane: Unreal's undefined, taken as 0");
        assertEquals(1.5f, plane.planeDot(new Vector3f(3f, 2f, 1f)), EPS);
        assertVector(new Vector3f(3f, 0.5f, 1f), plane.project(new Vector3f(3f, 2f, 1f)));
        plane.translateBy(new Vector3f(0f, 0.25f, 0f));
        assertEquals(0.75f, plane.w, EPS);
    }

    @Test
    void aPlaneCarriedByAMatrixStaysThePlaneOfTheCarriedPoints() {
        Plane3 plane = new Plane3().set(new Vector3f(0f, 0.5f, 0f), new Vector3f(0f, 1f, 0f));
        Matrix4f m = new Matrix4f()
                .translation(2f, 2f, 3f)
                .rotateZ((float) Math.toRadians(90))
                .scale(2f);
        Vector3f onPlane = new Vector3f(1f, 0.5f, -1f);
        m.transformPosition(onPlane);
        plane.transformBy(m, new Matrix3f(), new Vector3f());
        assertEquals(0f, plane.planeDot(onPlane), EPS, "a carried point is still on the carried plane");
        assertEquals(1f, plane.normal.length(), EPS, "unit normal");
        assertEquals(-1f, plane.normal.x, EPS, "up turned to -x by the quarter turn about z: " + plane.normal);
        // the plane's point moved too: y = 0.5 became x = 2 − 1, and the normal now faces −x, so w = −1
        assertEquals(-1f, plane.w, EPS, "the carried plane's distance: " + plane);
    }

    private static void assertVector(Vector3f expected, Vector3f actual) {
        assertEquals(expected.x, actual.x, EPS, "x of " + actual);
        assertEquals(expected.y, actual.y, EPS, "y of " + actual);
        assertEquals(expected.z, actual.z, EPS, "z of " + actual);
    }
}

package com.lowdragmc.entitystudio.core.rigvm.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigAxis;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.units.RigSpatialMath.ClampSpatialMode;
import com.lowdragmc.entitystudio.core.rigvm.units.RigSpatialMath.Scratch;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

/**
 * The vector, rotation and transform nodes, each called as the method it is. What is expected is worked out here by
 * hand: a quarter turn about y takes x to minus z and z to x, and the rest follows from that.
 */
class RigSpatialUnitsTest {

    private static final float EPS = 1e-5f;
    private static final float QUARTER = (float) (Math.PI / 2);
    private static final Vector3fc X = new Vector3f(1f, 0f, 0f);
    private static final Vector3fc Y = new Vector3f(0f, 1f, 0f);
    private static final Vector3fc Z = new Vector3f(0f, 0f, 1f);
    private static final Vector3fc NONE = new Vector3f();

    private static Vector3f v(float x, float y, float z) {
        return new Vector3f(x, y, z);
    }

    private static void near(float x, float y, float z, Vector3fc actual) {
        assertTrue(
                actual.distance(x, y, z) < 1e-4f, () -> "expected (" + x + ", " + y + ", " + z + ") but was " + actual);
    }

    private static Quaternionf aboutY(float radians) {
        return new Quaternionf().rotationY(radians);
    }

    /** Where a rotation takes a vector. */
    private static Vector3f turned(Quaternionf rotation, Vector3fc vector) {
        Vector3f result = new Vector3f();
        RigQuatUnits.rotateVector(rotation, vector, result);
        return result;
    }

    private static Trs transform(float tx, float ty, float tz, Quaternionf rotation, float scale) {
        Trs t = new Trs();
        t.translation.set(tx, ty, tz);
        t.rotation.set(rotation);
        t.scale.set(scale);
        return t;
    }

    // ------------------------------------------------------------------------------------------------ vectors

    @Test
    void makingVectorsAndTakingThemApart() {
        Vector3f r = new Vector3f();
        RigVectorUnits.makeVector(1f, 2f, 3f, r);
        near(1f, 2f, 3f, r);
        FloatRef x = new FloatRef();
        FloatRef y = new FloatRef();
        FloatRef z = new FloatRef();
        RigVectorUnits.breakVector(v(4f, 5f, 6f), x, y, z);
        assertEquals(4f, x.value);
        assertEquals(5f, y.value);
        assertEquals(6f, z.value);
        RigVectorUnits.fromFloat(2.5f, r);
        near(2.5f, 2.5f, 2.5f, r);
    }

    @Test
    void arithmeticOnVectorsANumberAtATime() {
        Vector3f r = new Vector3f();
        RigVectorUnits.addVectors(v(1f, 2f, 3f), v(10f, 20f, 30f), r);
        near(11f, 22f, 33f, r);
        RigVectorUnits.subtractVectors(v(1f, 2f, 3f), v(10f, 20f, 30f), r);
        near(-9f, -18f, -27f, r);
        RigVectorUnits.multiplyVectors(v(1f, 2f, 3f), v(2f, 3f, 4f), r);
        near(2f, 6f, 12f, r);
        RigVectorUnits.scaleVector(v(1f, 2f, 3f), -2f, r);
        near(-2f, -4f, -6f, r);
        RigVectorUnits.divideVectors(v(2f, 6f, 12f), v(2f, 3f, 4f), r);
        near(1f, 2f, 3f, r);
        RigVectorUnits.divideVectors(v(2f, 6f, 12f), v(2f, 0f, 4f), r);
        near(0f, 0f, 0f, r);
        RigVectorUnits.moduloVectors(v(7f, -7f, 7.5f), v(3f, 3f, 2f), r);
        near(1f, -1f, 1.5f, r);
        RigVectorUnits.moduloVectors(v(7f, 7f, 7f), v(3f, -1f, 2f), r);
        near(0f, 0f, 0f, r);
        RigVectorUnits.minVectors(v(1f, 5f, 3f), v(2f, 4f, 3f), r);
        near(1f, 4f, 3f, r);
        RigVectorUnits.maxVectors(v(1f, 5f, 3f), v(2f, 4f, 3f), r);
        near(2f, 5f, 3f, r);
        RigVectorUnits.negateVector(v(1f, -2f, 3f), r);
        near(-1f, 2f, -3f, r);
        RigVectorUnits.absVector(v(1f, -2f, -3f), r);
        near(1f, 2f, 3f, r);
        RigVectorUnits.floorVector(v(1.5f, -1.5f, 2f), r);
        near(1f, -2f, 2f, r);
        RigVectorUnits.ceilVector(v(1.5f, -1.5f, 2f), r);
        near(2f, -1f, 2f, r);
        RigVectorUnits.roundVector(v(1.5f, -1.5f, 2.4f), r);
        near(2f, -1f, 2f, r);
        RigVectorUnits.signVector(v(-3f, 0f, 3f), r);
        near(-1f, 1f, 1f, r);
        RigVectorUnits.clampVector(v(-1f, 0.5f, 9f), v(0f, 0f, 0f), v(1f, 1f, 2f), r);
        near(0f, 0.5f, 2f, r);
        RigVectorUnits.lerpVectors(v(0f, 10f, -4f), v(4f, 20f, 4f), 0.25f, r);
        near(1f, 12.5f, -2f, r);
        RigVectorUnits.degreesVector(v((float) Math.PI, QUARTER, 0f), r);
        near(180f, 90f, 0f, r);
        RigVectorUnits.radiansVector(v(180f, 90f, 0f), r);
        near((float) Math.PI, QUARTER, 0f, r);
    }

    @Test
    void aVectorFromOneRangeInAnother() {
        Vector3f r = new Vector3f();
        // a quarter, a half and one and a half of the way through each source range
        RigVectorUnits.remapVector(
                v(1f, 5f, 3f), v(0f, 0f, 0f), v(4f, 10f, 2f), v(0f, 100f, -1f), v(8f, 200f, 1f), false, r);
        near(2f, 150f, 2f, r);
        RigVectorUnits.remapVector(
                v(1f, 5f, 3f), v(0f, 0f, 0f), v(4f, 10f, 2f), v(0f, 100f, -1f), v(8f, 200f, 1f), true, r);
        near(2f, 150f, 1f, r);
        RigVectorUnits.remapVector(
                v(1f, 5f, 3f), v(0f, 0f, 0f), v(4f, 0f, 2f), v(0f, 100f, -1f), v(8f, 200f, 1f), false, r);
        near(0f, 100f, -1f, r);
    }

    @Test
    void lengthsAndDirections() {
        assertEquals(25f, RigVectorUnits.lengthSquared(v(3f, 4f, 0f)), EPS);
        assertEquals(5f, RigVectorUnits.length(v(3f, 4f, 0f)), EPS);
        assertEquals(5f, RigVectorUnits.distance(v(1f, 1f, 1f), v(4f, 5f, 1f)), EPS);
        assertEquals(11f, RigVectorUnits.dot(v(1f, 2f, 3f), v(3f, 1f, 2f)), EPS);
        Vector3f r = new Vector3f();
        RigVectorUnits.cross(X, Y, r);
        near(0f, 0f, 1f, r);
        RigVectorUnits.cross(Y, X, r);
        near(0f, 0f, -1f, r);
        RigVectorUnits.unit(v(3f, 4f, 0f), r);
        near(0.6f, 0.8f, 0f, r);
        RigVectorUnits.unit(NONE, r);
        near(0f, 0f, 0f, r);
        RigVectorUnits.setLength(v(3f, 4f, 0f), 10f, r);
        near(6f, 8f, 0f, r);
        RigVectorUnits.setLength(NONE, 10f, r);
        near(0f, 0f, 0f, r);
        RigVectorUnits.clampLength(v(3f, 4f, 0f), 0f, 2.5f, r);
        near(1.5f, 2f, 0f, r);
        RigVectorUnits.clampLength(v(3f, 4f, 0f), 10f, 20f, r);
        near(6f, 8f, 0f, r);
        RigVectorUnits.clampLength(v(3f, 4f, 0f), 1f, 20f, r);
        near(3f, 4f, 0f, r);
        assertTrue(RigVectorUnits.isNearlyZero(v(0.001f, -0.001f, 0f), 0.01f));
        assertFalse(RigVectorUnits.isNearlyZero(v(0.001f, -0.1f, 0f), 0.01f));
        assertTrue(RigVectorUnits.isNearlyEqual(v(1f, 2f, 3f), v(1.05f, 1.95f, 3f), 0.1f));
        assertFalse(RigVectorUnits.isNearlyEqual(v(1f, 2f, 3f), v(1.05f, 1.5f, 3f), 0.1f));
    }

    @Test
    void howTwoVectorsStandToEachOther() {
        assertEquals(QUARTER, RigVectorUnits.angle(v(2f, 0f, 0f), v(0f, 0f, 5f)), EPS);
        assertEquals((float) Math.PI, RigVectorUnits.angle(X, v(-3f, 0f, 0f)), 1e-3f);
        assertEquals((float) (Math.PI / 4), RigVectorUnits.angle(X, v(1f, 1f, 0f)), EPS);
        assertEquals(0f, RigVectorUnits.angle(X, NONE), "no angle to no vector");
        assertTrue(RigVectorUnits.parallel(v(2f, 0f, 0f), v(-5f, 0f, 0f)), "opposite is along the same line");
        assertFalse(RigVectorUnits.parallel(X, v(1f, 0.1f, 0f)));
        assertFalse(RigVectorUnits.parallel(X, NONE));
        assertTrue(RigVectorUnits.orthogonal(v(2f, 0f, 0f), v(0f, 0f, 7f)));
        assertFalse(RigVectorUnits.orthogonal(X, v(0.1f, 1f, 0f)));
        assertFalse(RigVectorUnits.orthogonal(X, NONE));
        Vector3f r = new Vector3f();
        // a mirror facing up y, whatever the length of its normal, turns only the y round
        RigVectorUnits.mirrorOnNormal(v(1f, 2f, 3f), v(0f, 2f, 0f), r);
        near(1f, -2f, 3f, r);
        RigVectorUnits.mirrorOnNormal(v(1f, 2f, 3f), NONE, r);
        near(0f, 0f, 0f, r);
        RigVectorUnits.makeRelative(v(5f, 5f, 5f), v(1f, 2f, 3f), r);
        near(4f, 3f, 2f, r);
        RigVectorUnits.makeAbsolute(v(4f, 3f, 2f), v(1f, 2f, 3f), r);
        near(5f, 5f, 5f, r);
    }

    @Test
    void pointsAndPlanes() {
        Vector3f r = new Vector3f();
        FloatRef distance = new FloatRef();
        // straight down from height 5 onto the floor at height 2
        RigVectorUnits.intersectPlane(v(1f, 5f, 1f), v(0f, -1f, 0f), v(0f, 2f, 0f), Y, r, distance);
        near(1f, 2f, 1f, r);
        assertEquals(3f, distance.value, EPS);
        // on a slant: down one for each one along x, three down to the floor
        RigVectorUnits.intersectPlane(v(1f, 5f, 1f), v(1f, -1f, 0f), v(0f, 2f, 0f), Y, r, distance);
        near(4f, 2f, 1f, r);
        assertEquals((float) Math.sqrt(18.0), distance.value, EPS);
        RigVectorUnits.intersectPlane(v(1f, 5f, 1f), X, v(0f, 2f, 0f), Y, r, distance);
        near(0f, 0f, 0f, r);
        assertEquals(0f, distance.value, "a line along the plane never meets it");

        FloatRef signed = new FloatRef();
        RigVectorUnits.distanceToPlane(v(1f, 5f, 1f), v(0f, 2f, 0f), v(0f, 3f, 0f), r, signed);
        near(1f, 2f, 1f, r);
        assertEquals(3f, signed.value, EPS, "whatever the length of the normal");
        RigVectorUnits.distanceToPlane(v(1f, -1f, 1f), v(0f, 2f, 0f), Y, r, signed);
        assertEquals(-3f, signed.value, EPS, "behind the plane");
        RigVectorUnits.distanceToPlane(v(1f, -1f, 1f), v(0f, 2f, 0f), NONE, r, signed);
        near(0f, 0f, 0f, r);
        assertEquals(0f, signed.value);
    }

    @Test
    void aPointKeptInOrOutOfAShape() {
        Scratch scratch = new Scratch();
        Trs here = new Trs();
        Vector3f r = new Vector3f();
        // above a floor
        RigVectorUnits.clampSpatially(v(1f, -5f, 2f), RigAxis.Y, ClampSpatialMode.PLANE, 0f, 100f, here, r, scratch);
        near(1f, 0f, 2f, r);
        // with no most, only the least
        RigVectorUnits.clampSpatially(v(1f, 1f, 2f), RigAxis.Y, ClampSpatialMode.PLANE, 2f, 0f, here, r, scratch);
        near(1f, 2f, 2f, r);
        RigVectorUnits.clampSpatially(v(1f, 7f, 2f), RigAxis.Y, ClampSpatialMode.PLANE, 2f, 0f, here, r, scratch);
        near(1f, 7f, 2f, r);
        // between two cylinders round y, of radius 2 and 4: how high it is does not matter
        RigVectorUnits.clampSpatially(v(1f, 9f, 0f), RigAxis.Y, ClampSpatialMode.CYLINDER, 2f, 4f, here, r, scratch);
        near(2f, 9f, 0f, r);
        RigVectorUnits.clampSpatially(v(6f, 9f, 0f), RigAxis.Y, ClampSpatialMode.CYLINDER, 2f, 4f, here, r, scratch);
        near(4f, 9f, 0f, r);
        // out of a sphere of radius 2
        RigVectorUnits.clampSpatially(v(0f, 1f, 0f), RigAxis.X, ClampSpatialMode.SPHERE, 2f, 0f, here, r, scratch);
        near(0f, 2f, 0f, r);
        RigVectorUnits.clampSpatially(v(0f, 5f, 0f), RigAxis.X, ClampSpatialMode.SPHERE, 2f, 0f, here, r, scratch);
        near(0f, 5f, 0f, r);
        // out of a capsule along y, of radius 1 and 6 from end to end: its round ends are centred at y = 2 and -2
        RigVectorUnits.clampSpatially(v(0.5f, 1f, 0f), RigAxis.Y, ClampSpatialMode.CAPSULE, 1f, 6f, here, r, scratch);
        near(1f, 1f, 0f, r);
        RigVectorUnits.clampSpatially(v(0f, 2.5f, 0f), RigAxis.Y, ClampSpatialMode.CAPSULE, 1f, 6f, here, r, scratch);
        near(0f, 3f, 0f, r);
        RigVectorUnits.clampSpatially(v(0f, -2.5f, 0f), RigAxis.Y, ClampSpatialMode.CAPSULE, 1f, 6f, here, r, scratch);
        near(0f, -3f, 0f, r);
        RigVectorUnits.clampSpatially(v(0f, 5f, 0f), RigAxis.Y, ClampSpatialMode.CAPSULE, 1f, 6f, here, r, scratch);
        near(0f, 5f, 0f, r);
        // a capsule no longer than it is wide is a sphere
        RigVectorUnits.clampSpatially(v(0f, 0.5f, 0f), RigAxis.Y, ClampSpatialMode.CAPSULE, 1f, 1f, here, r, scratch);
        near(0f, 1f, 0f, r);
        // and a shape standing somewhere else: a wall at x = 10
        Trs there = transform(10f, 0f, 0f, new Quaternionf(), 1f);
        RigVectorUnits.clampSpatially(v(8f, 3f, 0f), RigAxis.X, ClampSpatialMode.PLANE, 0f, 0f, there, r, scratch);
        near(10f, 3f, 0f, r);
    }

    @Test
    void aPointInAMirrorThatStandsSomewhere() {
        Scratch scratch = new Scratch();
        Vector3f r = new Vector3f();
        // a mirror across x standing at x = 1: 3 is two in front of it, and shows two behind
        Trs mirror = transform(1f, 0f, 0f, new Quaternionf(), 1f);
        RigVectorUnits.mirror(v(3f, 1f, 4f), RigAxis.X, RigAxis.Z, mirror, r, scratch);
        near(-1f, 1f, 4f, r);
        RigVectorUnits.mirror(v(3f, 1f, 4f), RigAxis.Z, RigAxis.Z, new Trs(), r, scratch);
        near(3f, 1f, -4f, r);
    }

    @Test
    void theSumAndTheMeanOfAnArrayOfVectors() {
        RigArray array = new RigArray(RigType.VECTOR3);
        array.add(v(1f, 2f, 3f));
        array.add(v(3f, 2f, 1f));
        array.add(v(2f, 2f, -1f));
        Vector3f r = new Vector3f();
        RigVectorUnits.arraySum(array, r);
        near(6f, 6f, 3f, r);
        RigVectorUnits.arrayAverage(array, r);
        near(2f, 2f, 1f, r);
        RigVectorUnits.arrayAverage(new RigArray(RigType.VECTOR3), r);
        near(0f, 0f, 0f, r);
    }

    // ---------------------------------------------------------------------------------------------- rotations

    @Test
    void aRotationAboutAnAxisIsInRadiansAndGoesTheRightHandWay() {
        Quaternionf q = new Quaternionf();
        RigQuatUnits.fromAxisAngle(v(0f, 5f, 0f), QUARTER, q);
        near(0f, 0f, -1f, turned(q, X));
        near(1f, 0f, 0f, turned(q, Z));
        near(0f, 1f, 0f, turned(q, Y));
        RigQuatUnits.fromAxisAngle(NONE, QUARTER, q);
        near(1f, 0f, 0f, turned(q, X));
        RigQuatUnits.makeRotation(0f, 0f, 0f, 1f, q);
        near(0f, 0f, 1f, turned(q, Z));
        // the same quarter turn from its four numbers
        float half = (float) Math.sin(Math.PI / 4);
        RigQuatUnits.makeRotation(0f, half, 0f, half, q);
        near(0f, 0f, -1f, turned(q, X));
    }

    @Test
    void aRotationToAndFromThreeAngles() {
        Quaternionf q = new Quaternionf();
        RigQuatUnits.fromEuler(v(0f, 90f, 0f), EulerRotationOrder.XYZ, q);
        near(0f, 0f, -1f, turned(q, X));
        Vector3f angles = new Vector3f();
        // (not the quarter turn itself: there the middle angle is where a float can no longer tell it to a hundredth)
        RigQuatUnits.toEuler(aboutY((float) Math.toRadians(60.0)), EulerRotationOrder.XYZ, angles);
        assertTrue(angles.distance(0f, 60f, 0f) < 1e-3f, angles.toString());
        // in the order x y z a point is turned about z first: x goes to y, and then about x that goes to z
        RigQuatUnits.fromEuler(v(90f, 0f, 90f), EulerRotationOrder.XYZ, q);
        near(0f, 0f, 1f, turned(q, X));
        // the other way round it is turned about x first, which leaves x be, and then about z
        RigQuatUnits.fromEuler(v(90f, 0f, 90f), EulerRotationOrder.ZYX, q);
        near(0f, 1f, 0f, turned(q, X));
        RigQuatUnits.fromEuler(v(20f, -35f, 50f), EulerRotationOrder.YZX, q);
        RigQuatUnits.toEuler(q, EulerRotationOrder.YZX, angles);
        assertTrue(angles.distance(20f, -35f, 50f) < 1e-3f, angles.toString());
    }

    @Test
    void theRotationFromOneVectorToAnother() {
        Quaternionf q = new Quaternionf();
        RigQuatUnits.fromTwoVectors(v(3f, 0f, 0f), v(0f, 0f, 7f), q);
        near(0f, 0f, 1f, turned(q, X));
        near(0f, 1f, 0f, turned(q, Y));
        RigQuatUnits.fromTwoVectors(X, v(-2f, 0f, 0f), q);
        near(-1f, 0f, 0f, turned(q, X));
        assertEquals(1f, q.lengthSquared(), EPS);
        RigQuatUnits.fromTwoVectors(X, NONE, q);
        near(1f, 0f, 0f, turned(q, X));
        RigQuatUnits.fromTwoVectors(Y, Y, q);
        near(0f, 0f, 1f, turned(q, Z));
    }

    @Test
    void theAxisAndAngleOfARotation() {
        Vector3f axis = new Vector3f();
        FloatRef angle = new FloatRef();
        RigQuatUnits.toAxisAngle(new Quaternionf().fromAxisAngleRad(0f, 0f, 1f, 2f), axis, angle);
        near(0f, 0f, 1f, axis);
        assertEquals(2f, angle.value, EPS);
        // four radians one way is the short way round the other: two pi less four
        RigQuatUnits.toAxisAngle(new Quaternionf().fromAxisAngleRad(0f, 0f, 1f, 4f), axis, angle);
        near(0f, 0f, 1f, axis);
        assertEquals(4f - (float) (Math.PI * 2), angle.value, EPS);
        RigQuatUnits.toAxisAngle(new Quaternionf(), axis, angle);
        near(1f, 0f, 0f, axis);
        assertEquals(0f, angle.value);
        // not made one long first: the same answer
        RigQuatUnits.toAxisAngle(
                new Quaternionf().fromAxisAngleRad(0f, 0f, 1f, 2f).mul(3f), axis, angle);
        near(0f, 0f, 1f, axis);
        assertEquals(2f, angle.value, EPS);
    }

    @Test
    void whereARotationPutsTheAxes() {
        Vector3f x = new Vector3f();
        Vector3f y = new Vector3f();
        Vector3f z = new Vector3f();
        RigQuatUnits.toVectors(aboutY(QUARTER), x, y, z);
        near(0f, 0f, -1f, x);
        near(0f, 1f, 0f, y);
        near(1f, 0f, 0f, z);
        Vector3f r = new Vector3f();
        RigQuatUnits.axis(aboutY(QUARTER), RigAxis.X, r);
        near(0f, 0f, -1f, r);
        RigQuatUnits.axis(aboutY(QUARTER), RigAxis.Y, r);
        near(0f, 1f, 0f, r);
        RigQuatUnits.axis(aboutY(QUARTER), RigAxis.Z, r);
        near(1f, 0f, 0f, r);
        RigTransformUnits.toVectors(transform(5f, 5f, 5f, aboutY(QUARTER), 3f), x, y, z);
        near(0f, 0f, -1f, x);
        near(1f, 0f, 0f, z);
    }

    @Test
    void rotationsTogetherAndApart() {
        Quaternionf q = new Quaternionf();
        Quaternionf aboutX = new Quaternionf().rotationX(QUARTER);
        // b first: about x takes y to z; then a, about y, takes z to x
        RigQuatUnits.multiplyRotations(aboutY(QUARTER), aboutX, q);
        near(1f, 0f, 0f, turned(q, Y));
        RigQuatUnits.inverseRotation(aboutY(QUARTER), q);
        near(0f, 0f, 1f, turned(q, X));
        RigQuatUnits.slerp(new Quaternionf(), aboutY(QUARTER), 0.5f, q);
        float half = (float) Math.sqrt(0.5);
        near(half, 0f, -half, turned(q, X));
        RigQuatUnits.scaleRotation(aboutY(0.5f), 2f, q);
        near((float) Math.cos(1.0), 0f, (float) -Math.sin(1.0), turned(q, X));
        RigQuatUnits.scaleRotation(aboutY(QUARTER), -1f, q);
        near(0f, 0f, 1f, turned(q, X));
        RigQuatUnits.scaleRotation(new Quaternionf(), 5f, q);
        near(1f, 0f, 0f, turned(q, X));
        assertEquals(1f, RigQuatUnits.dot(aboutY(1f), aboutY(1f)), EPS);
        assertEquals(0f, RigQuatUnits.dot(new Quaternionf(), aboutY((float) Math.PI)), EPS);
        RigQuatUnits.normalizeRotation(new Quaternionf(0f, 0f, 0f, 2f), q);
        assertEquals(1f, q.w, EPS);
        RigQuatUnits.normalizeRotation(new Quaternionf(0f, 0f, 0f, 0f), q);
        assertEquals(1f, q.w, EPS, "four nothings are no rotation");
        // in the space of a parent turned a quarter about y, a quarter turn about x is about the parent's x
        Quaternionf global = new Quaternionf();
        RigQuatUnits.makeAbsolute(aboutX, aboutY(QUARTER), global);
        near(1f, 0f, 0f, turned(global, Y));
        RigQuatUnits.makeRelative(global, aboutY(QUARTER), q);
        near(0f, 0f, 1f, turned(q, Y));
    }

    @Test
    void aRotationAsATurnAboutAnAxisAndTheRest() {
        Quaternionf swingIn = new Quaternionf().rotationZ(0.3f);
        Quaternionf twistIn = new Quaternionf().rotationX(0.7f);
        Quaternionf both = new Quaternionf(swingIn).mul(twistIn);
        Quaternionf swing = new Quaternionf();
        Quaternionf twist = new Quaternionf();
        RigQuatUnits.swingTwist(both, v(4f, 0f, 0f), swing, twist);
        // the twist is the turn about x and nothing else: it leaves x where it is and takes y where 0.7 does
        near(1f, 0f, 0f, turned(twist, X));
        near(0f, (float) Math.cos(0.7), (float) Math.sin(0.7), turned(twist, Y));
        near((float) Math.cos(0.3), (float) Math.sin(0.3), 0f, turned(swing, X));
        near(0f, 0f, 1f, turned(swing, Z));
        RigQuatUnits.swingTwist(both, NONE, swing, twist);
        assertEquals(1f, swing.w, EPS);
        assertEquals(1f, twist.w, EPS);
    }

    @Test
    void aRotationInAMirror() {
        Scratch scratch = new Scratch();
        Quaternionf q = new Quaternionf();
        // no rotation, mirrored across x keeping its x and y: x points back, y stays, and z has to turn too
        RigQuatUnits.mirror(new Quaternionf(), RigAxis.X, RigAxis.Z, new Trs(), q, scratch);
        near(-1f, 0f, 0f, turned(q, X));
        near(0f, 1f, 0f, turned(q, Y));
        near(0f, 0f, -1f, turned(q, Z));
        // keeping its y and z instead: those are as a mirror across x shows them, unmoved, and x is too
        RigQuatUnits.mirror(new Quaternionf(), RigAxis.X, RigAxis.X, new Trs(), q, scratch);
        near(1f, 0f, 0f, turned(q, X));
        near(0f, 1f, 0f, turned(q, Y));
        // a quarter turn about y puts x at minus z and z at x; across x those show as minus z and minus x
        RigQuatUnits.mirror(aboutY(QUARTER), RigAxis.X, RigAxis.Y, new Trs(), q, scratch);
        near(0f, 0f, -1f, turned(q, X));
        near(-1f, 0f, 0f, turned(q, Z));
        near(0f, -1f, 0f, turned(q, Y));
    }

    @Test
    void theRotationThatPointsXAlongAVectorWithoutRolling() {
        Quaternionf q = new Quaternionf();
        RigQuatUnits.fromXVector(v(0f, 0f, -3f), q);
        near(0f, 0f, -1f, turned(q, X));
        near(0f, 1f, 0f, turned(q, Y));
        RigQuatUnits.fromXVector(v(0f, 2f, 0f), q);
        near(0f, 1f, 0f, turned(q, X));
        RigQuatUnits.fromXVector(v(1f, 1f, 1f), q);
        float third = (float) Math.sqrt(1.0 / 3.0);
        near(third, third, third, turned(q, X));
        assertEquals(0f, turned(q, Z).y, EPS, "its z stays level");
        RigQuatUnits.fromXVector(NONE, q);
        assertEquals(1f, q.w, EPS);
    }

    // --------------------------------------------------------------------------------------------- transforms

    @Test
    void makingTransformsAndTakingThemApart() {
        Trs t = new Trs();
        RigTransformUnits.makeTransform(v(1f, 2f, 3f), aboutY(QUARTER), v(2f, 2f, 2f), t);
        near(1f, 2f, 3f, t.translation);
        near(2f, 2f, 2f, t.scale);
        near(0f, 0f, -1f, turned(t.rotation, X));
        Vector3f translation = new Vector3f();
        Quaternionf rotation = new Quaternionf();
        Vector3f scale = new Vector3f();
        RigTransformUnits.breakTransform(t, translation, rotation, scale);
        near(1f, 2f, 3f, translation);
        near(2f, 2f, 2f, scale);
        near(0f, 0f, -1f, turned(rotation, X));
        RigTransformUnits.fromSrt(v(4f, 5f, 6f), v(0f, 90f, 0f), EulerRotationOrder.XYZ, v(1f, 3f, 1f), t);
        near(4f, 5f, 6f, t.translation);
        near(1f, 3f, 1f, t.scale);
        near(0f, 0f, -1f, turned(t.rotation, X));
    }

    @Test
    void aPointAndADirectionThroughATransform() {
        Trs t = transform(0f, 5f, 0f, aboutY(QUARTER), 2f);
        Vector3f r = new Vector3f();
        // twice as big, a quarter turn, then up five
        RigTransformUnits.transformLocation(t, X, r);
        near(0f, 5f, -2f, r);
        // a direction is sized and turned and not moved
        RigTransformUnits.rotateVector(t, X, r);
        near(0f, 0f, -2f, r);
    }

    @Test
    void oneTransformInTheSpaceOfAnother() {
        Trs child = transform(1f, 0f, 0f, new Quaternionf(), 1f);
        Trs parent = transform(0f, 5f, 0f, aboutY(QUARTER), 2f);
        Trs r = new Trs();
        // a then b: a as it stands in the space of b
        RigTransformUnits.multiplyTransforms(child, parent, r);
        near(0f, 5f, -2f, r.translation);
        near(2f, 2f, 2f, r.scale);
        near(0f, 0f, -1f, turned(r.rotation, X));
        Trs global = new Trs();
        RigTransformUnits.makeAbsolute(child, parent, global);
        near(0f, 5f, -2f, global.translation);
        RigTransformUnits.makeRelative(global, parent, r);
        near(1f, 0f, 0f, r.translation);
        near(1f, 1f, 1f, r.scale);
        near(1f, 0f, 0f, turned(r.rotation, X));
        // undone: a point sent through and back is where it was
        Trs back = new Trs();
        RigTransformUnits.inverseTransform(parent, back);
        Vector3f point = new Vector3f();
        RigTransformUnits.transformLocation(parent, v(3f, -1f, 2f), point);
        RigTransformUnits.transformLocation(back, point, point);
        near(3f, -1f, 2f, point);
        RigTransformUnits.lerpTransforms(new Trs(), transform(4f, 0f, 0f, aboutY(QUARTER), 3f), 0.5f, r);
        near(2f, 0f, 0f, r.translation);
        near(2f, 2f, 2f, r.scale);
        float half = (float) Math.sqrt(0.5);
        near(half, 0f, -half, turned(r.rotation, X));
    }

    @Test
    void aChainOfTransformsFromLocalToGlobalAndBack() {
        RigArray chain = new RigArray(RigType.TRANSFORM);
        for (int i = 0; i < 3; i++) {
            chain.add(transform(1f, 0f, 0f, new Quaternionf(), 1f));
        }
        RigArray none = new RigArray(RigType.INT);
        Trs root = transform(0f, 10f, 0f, new Quaternionf(), 1f);
        RigTransformUnits.accumulateArray(chain, RigSpace.GLOBAL, root, none);
        near(1f, 10f, 0f, chain.<Trs>get(0).translation);
        near(2f, 10f, 0f, chain.<Trs>get(1).translation);
        near(3f, 10f, 0f, chain.<Trs>get(2).translation);
        RigTransformUnits.accumulateArray(chain, RigSpace.LOCAL, root, none);
        for (int i = 0; i < 3; i++) {
            near(1f, 0f, 0f, chain.<Trs>get(i).translation);
        }
        // told who hangs under whom: the third under the first, not the second
        RigArray parents = new RigArray(RigType.INT);
        parents.addInt(-1);
        parents.addInt(0);
        parents.addInt(0);
        RigTransformUnits.accumulateArray(chain, RigSpace.GLOBAL, root, parents);
        near(2f, 10f, 0f, chain.<Trs>get(1).translation);
        near(2f, 10f, 0f, chain.<Trs>get(2).translation);
        RigTransformUnits.accumulateArray(chain, RigSpace.LOCAL, root, parents);
        near(1f, 0f, 0f, chain.<Trs>get(2).translation);
        // a parent that is not before its child counts as none; and too few parents does nothing
        parents.setInt(1, 2);
        RigTransformUnits.accumulateArray(chain, RigSpace.GLOBAL, root, parents);
        near(1f, 10f, 0f, chain.<Trs>get(1).translation);
        RigTransformUnits.accumulateArray(chain, RigSpace.LOCAL, root, parents);
        parents.removeAt(2);
        RigTransformUnits.accumulateArray(chain, RigSpace.GLOBAL, root, parents);
        near(1f, 0f, 0f, chain.<Trs>get(0).translation);
    }

    @Test
    void anArrayOfTransformsAsThreeArrays() {
        RigArray transforms = new RigArray(RigType.TRANSFORM);
        transforms.add(transform(1f, 2f, 3f, aboutY(QUARTER), 2f));
        transforms.add(transform(4f, 5f, 6f, new Quaternionf(), 1f));
        RigArray translations = new RigArray(RigType.VECTOR3);
        RigArray rotations = new RigArray(RigType.QUAT);
        RigArray scales = new RigArray(RigType.VECTOR3);
        RigTransformUnits.arrayToSrt(transforms, translations, rotations, scales);
        assertEquals(2, translations.size());
        near(1f, 2f, 3f, translations.<Vector3f>get(0));
        near(4f, 5f, 6f, translations.<Vector3f>get(1));
        near(2f, 2f, 2f, scales.<Vector3f>get(0));
        near(0f, 0f, -1f, turned(rotations.<Quaternionf>get(0), X));
        near(1f, 0f, 0f, turned(rotations.<Quaternionf>get(1), X));
    }

    @Test
    void aTransformKeptInAShapeAndShownInAMirror() {
        Scratch scratch = new Scratch();
        Trs r = new Trs();
        Trs value = transform(1f, -5f, 2f, aboutY(QUARTER), 3f);
        RigTransformUnits.clampSpatially(value, RigAxis.Y, ClampSpatialMode.PLANE, 0f, 100f, new Trs(), r, scratch);
        near(1f, 0f, 2f, r.translation);
        near(3f, 3f, 3f, r.scale);
        near(0f, 0f, -1f, turned(r.rotation, X));

        // a mirror across x standing at x = 1
        Trs mirror = transform(1f, 0f, 0f, new Quaternionf(), 1f);
        RigTransformUnits.mirror(
                transform(3f, 1f, 4f, new Quaternionf(), 1f), RigAxis.X, RigAxis.Z, mirror, r, scratch);
        near(-1f, 1f, 4f, r.translation);
        near(-1f, 0f, 0f, turned(r.rotation, X));
        near(0f, 1f, 0f, turned(r.rotation, Y));
    }
}

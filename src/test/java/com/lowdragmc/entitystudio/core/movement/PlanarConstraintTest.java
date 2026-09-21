package com.lowdragmc.entitystudio.core.movement;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * <b>The arithmetic a plane constraint is made of</b> — the half that lives in the solver.
 *
 * <p>Both operations look trivial and both have a case that is not: a normal nobody normalised, and
 * a position far enough from the origin that subtracting it in float loses the answer.
 */
class PlanarConstraintTest {

    private static final float EPS = 1e-4f;

    @Test
    void projectionTakesOutWhatPointsOffThePlane() {
        Vector3f v = new Vector3f(3f, 4f, 5f);
        MovementUtils.projectOntoPlane(v, new Vector3f(0f, 0f, 1f));
        assertEquals(3f, v.x, EPS);
        assertEquals(4f, v.y, EPS);
        assertEquals(0f, v.z, EPS, "the component along the normal is gone");
    }

    /**
     * ⚠️ A normal nobody normalised. Dividing by its length squared is what makes {@code (0,0,2)}
     * the same plane as {@code (0,0,1)}; without it the projection over-corrects by the square of
     * the length and sends the vector out the other side.
     */
    @Test
    void aNormalThatIsNotUnitLengthNamesTheSamePlane() {
        Vector3f loose = new Vector3f(3f, 4f, 5f);
        Vector3f unit = new Vector3f(3f, 4f, 5f);
        MovementUtils.projectOntoPlane(loose, new Vector3f(0f, 0f, 7f));
        MovementUtils.projectOntoPlane(unit, new Vector3f(0f, 0f, 1f));
        assertEquals(unit.x, loose.x, EPS);
        assertEquals(unit.y, loose.y, EPS);
        assertEquals(unit.z, loose.z, EPS);
    }

    /** ⚠️ A zero normal names no plane, and leaves the body free rather than freezing it. */
    @Test
    void aZeroNormalLeavesTheVectorAlone() {
        Vector3f v = new Vector3f(3f, 4f, 5f);
        MovementUtils.projectOntoPlane(v, new Vector3f());
        assertEquals(3f, v.x, EPS);
        assertEquals(4f, v.y, EPS);
        assertEquals(5f, v.z, EPS);
    }

    /** A diagonal plane, so the projection is doing something an axis test could not tell apart. */
    @Test
    void aDiagonalPlaneIsProjectedOnto() {
        Vector3f normal = new Vector3f(1f, 0f, 1f);
        Vector3f v = new Vector3f(2f, 5f, 0f);
        MovementUtils.projectOntoPlane(v, normal);
        assertEquals(0f, v.dot(normal), EPS, "what is left lies in the plane");
        assertEquals(5f, v.y, EPS, "and the part that was already in it is untouched");
    }

    @Test
    void offPlaneMeasuresTheDistanceInUnitsOfTheNormal() {
        Vector3f normal = new Vector3f(0f, 0f, 1f);
        double plane = 64.5;
        assertEquals(0f, MovementUtils.offPlane(10, 70, 64.5, normal, plane), EPS);
        assertEquals(1.5f, MovementUtils.offPlane(10, 70, 66.0, normal, plane), EPS);
        assertEquals(-2f, MovementUtils.offPlane(10, 70, 62.5, normal, plane), EPS);
    }

    /**
     * ⚠️ The number is <b>in units of the normal</b>, not in blocks — a longer normal gives a
     * smaller number for the same drift. What has to be the same either way is the correction the
     * caller builds from it, {@code normal × off}, and that is what this asserts.
     *
     * <p>Worth stating as its own test because the obvious version of it ("a loose normal measures
     * the same distance") is false, and was written that way first.
     */
    @Test
    void theCorrectionIsUnaffectedByTheNormalsLength() {
        Vector3f unit = new Vector3f(0f, 0f, 1f);
        Vector3f loose = new Vector3f(0f, 0f, 9f);

        Vector3f fromUnit = new Vector3f(unit).mul(MovementUtils.offPlane(10, 70, 66.0, unit,
                MovementUtils.planeOffset(10, 70, 64.5, unit)));
        Vector3f fromLoose = new Vector3f(loose).mul(MovementUtils.offPlane(10, 70, 66.0, loose,
                MovementUtils.planeOffset(10, 70, 64.5, loose)));

        assertEquals(fromUnit.z, fromLoose.z, EPS);
        assertEquals(1.5f, fromUnit.z, EPS, "and it is the drift, in blocks");
    }

    /**
     * ⚠️⚠️⚠️ <b>Out where a float cannot name a coordinate at all.</b>
     *
     * <p>A Minecraft coordinate runs to 30,000,000 and a float has 24 bits of mantissa: one float
     * step out there is 2 blocks. The first version of this feature stored the plane as a
     * {@code Vector3f} origin, and every game test failed by half a block — GameTest places its
     * structures at coordinates like 10,875,603, which is how it was caught.
     *
     * <p>⭐ The <b>position along the plane</b> is large as well as the offset, so this is not just
     * about the subtraction: it is why the dot product is taken in doubles too.
     */
    @Test
    void theDistanceSurvivesFarFromSpawn() {
        Vector3f normal = new Vector3f(0f, 0f, 1f);
        double far = 29_000_000.0;
        double plane = MovementUtils.planeOffset(far, 70, 10_875_603.5, normal);
        assertEquals(0.2f, MovementUtils.offPlane(far, 70, 10_875_603.7, normal, plane), 1e-3f);
        assertEquals(0f, MovementUtils.offPlane(far, 70, 10_875_603.5, normal, plane), 1e-4f);
    }

    /** ⚠️ Zero is zero: a body exactly on its plane is not nudged. */
    @Test
    void aZeroNormalMeasuresNoDistance() {
        assertEquals(0f, MovementUtils.offPlane(10, 20, 30, new Vector3f(), 0), EPS);
    }

    /** {@code planeOffset} names the plane a point is already on, which is the caller's usual start. */
    @Test
    void planeOffsetNamesThePlaneAPointIsOn() {
        Vector3f normal = new Vector3f(1f, 0f, 1f);
        double plane = MovementUtils.planeOffset(3, 70, 5, normal);
        assertEquals(0f, MovementUtils.offPlane(3, 70, 5, normal, plane), EPS);
        assertEquals(0f, MovementUtils.offPlane(4, 70, 4, normal, plane), EPS,
                "and every other point on the same plane reads zero too");
    }
}

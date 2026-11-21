package com.lowdragmc.entitystudio.core.rigvm.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.BoolRef;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigBox;
import com.lowdragmc.entitystudio.core.rigvm.RigColor;
import com.lowdragmc.entitystudio.core.rigvm.RigRay;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

/** The box, ray, matrix and colour nodes, each called as the method it is. */
class RigGeometryUnitsTest {

    private static final float EPS = 1e-5f;
    private static final float QUARTER = (float) (Math.PI / 2);

    private static Vector3f v(float x, float y, float z) {
        return new Vector3f(x, y, z);
    }

    private static void near(float x, float y, float z, Vector3fc actual) {
        assertTrue(
                actual.distance(x, y, z) < 1e-4f, () -> "expected (" + x + ", " + y + ", " + z + ") but was " + actual);
    }

    private static RigBox box(float x0, float y0, float z0, float x1, float y1, float z1) {
        return new RigBox().set(v(x0, y0, z0), v(x1, y1, z1));
    }

    private static RigRay ray(float ox, float oy, float oz, float dx, float dy, float dz) {
        RigRay ray = new RigRay();
        ray.origin.set(ox, oy, oz);
        ray.direction.set(dx, dy, dz);
        return ray;
    }

    // ---------------------------------------------------------------------------------------------------- boxes

    @Test
    void theBoxThatHoldsSomePoints() {
        RigArray points = new RigArray(RigType.VECTOR3);
        points.add(v(1f, 5f, -2f));
        points.add(v(-3f, 2f, 4f));
        points.add(v(0f, 9f, 0f));
        RigBox box = new RigBox();
        Vector3f min = new Vector3f();
        Vector3f max = new Vector3f();
        Vector3f center = new Vector3f();
        Vector3f size = new Vector3f();
        RigGeometryUnits.boxFromArray(points, box, min, max, center, size);
        assertTrue(RigGeometryUnits.isBoxValid(box));
        near(-3f, 2f, -2f, min);
        near(1f, 9f, 4f, max);
        near(-1f, 5.5f, 1f, center);
        near(4f, 7f, 6f, size);
        RigGeometryUnits.boxFromArray(new RigArray(RigType.VECTOR3), box, min, max, center, size);
        assertTrue(RigGeometryUnits.isBoxValid(box), "of no points, the box that holds the point of nothing");
        near(0f, 0f, 0f, size);
        assertFalse(RigGeometryUnits.isBoxValid(new RigBox()));
        RigGeometryUnits.makeBox(v(0f, 0f, 0f), v(1f, 2f, 3f), box);
        near(1f, 2f, 3f, box.max);
    }

    @Test
    void whatABoxIs() {
        RigBox box = box(-1f, 0f, 2f, 3f, 2f, 8f);
        Vector3f center = new Vector3f();
        Vector3f size = new Vector3f();
        Vector3f extent = new Vector3f();
        RigGeometryUnits.boxCenter(box, center);
        near(1f, 1f, 5f, center);
        RigGeometryUnits.boxSize(box, size, extent);
        near(4f, 2f, 6f, size);
        near(2f, 1f, 3f, extent);
        assertEquals(48f, RigGeometryUnits.boxVolume(box), EPS);
        RigBox none = new RigBox();
        RigGeometryUnits.boxCenter(none, center);
        near(0f, 0f, 0f, center);
        RigGeometryUnits.boxSize(none, size, extent);
        near(0f, 0f, 0f, size);
        assertEquals(0f, RigGeometryUnits.boxVolume(none));
    }

    @Test
    void aBoxMovedAndGrown() {
        RigBox box = box(-1f, 0f, 2f, 3f, 2f, 8f);
        RigBox r = new RigBox();
        RigGeometryUnits.shiftBox(box, v(10f, 0f, -1f), r);
        near(9f, 0f, 1f, r.min);
        near(13f, 2f, 7f, r.max);
        RigGeometryUnits.moveBoxTo(box, v(0f, 0f, 0f), r);
        near(-2f, -1f, -3f, r.min);
        near(2f, 1f, 3f, r.max);
        RigGeometryUnits.expandBox(box, v(1f, 0.5f, 0f), r);
        near(-2f, -0.5f, 2f, r.min);
        near(4f, 2.5f, 8f, r.max);
        RigGeometryUnits.shiftBox(new RigBox(), v(1f, 1f, 1f), r);
        assertFalse(r.valid, "the box that holds nothing stays that");
        RigGeometryUnits.expandBox(new RigBox(), v(1f, 1f, 1f), r);
        assertFalse(r.valid);
    }

    @Test
    void theBoxThatHoldsABoxOnceItIsTurned() {
        // two wide, four high, six deep about the middle, turned a quarter about y: x and z change places
        RigBox box = box(-1f, -2f, -3f, 1f, 2f, 3f);
        Trs turn = new Trs();
        turn.rotation.rotationY(QUARTER);
        turn.translation.set(10f, 0f, 0f);
        RigBox r = new RigBox();
        RigGeometryUnits.transformBox(box, turn, r);
        near(7f, -2f, -1f, r.min);
        near(13f, 2f, 1f, r.max);
        // sized, and a middle that is not where the transform is
        Trs twice = new Trs();
        twice.scale.set(2f);
        RigGeometryUnits.transformBox(box(0f, 0f, 0f, 1f, 1f, 1f), twice, r);
        near(0f, 0f, 0f, r.min);
        near(2f, 2f, 2f, r.max);
        // an eighth of a turn about y: a unit square across x and z reaches the root of two across
        Trs eighth = new Trs();
        eighth.rotation.rotationY(QUARTER / 2);
        RigGeometryUnits.transformBox(box(-0.5f, 0f, -0.5f, 0.5f, 1f, 0.5f), eighth, r);
        float half = (float) Math.sqrt(0.5);
        near(-half, 0f, -half, r.min);
        near(half, 1f, half, r.max);
    }

    @Test
    void aPointAndABox() {
        RigBox box = box(0f, 0f, 0f, 2f, 2f, 2f);
        BoolRef valid = new BoolRef();
        FloatRef distance = new FloatRef();
        // three out along x and four up from the corner: five away
        RigGeometryUnits.distanceToBox(box, v(5f, 6f, 1f), false, valid, distance);
        assertTrue(valid.value);
        assertEquals(5f, distance.value, EPS);
        RigGeometryUnits.distanceToBox(box, v(5f, 6f, 1f), true, valid, distance);
        assertEquals(25f, distance.value, EPS);
        RigGeometryUnits.distanceToBox(box, v(1f, 1f, 1f), false, valid, distance);
        assertEquals(0f, distance.value, "inside");
        RigGeometryUnits.distanceToBox(new RigBox(), v(1f, 1f, 1f), false, valid, distance);
        assertFalse(valid.value);
        assertTrue(RigGeometryUnits.isInsideBox(box, v(1f, 1f, 1f)));
        assertTrue(RigGeometryUnits.isInsideBox(box, v(2f, 0f, 1f)), "its sides included");
        assertFalse(RigGeometryUnits.isInsideBox(box, v(2.1f, 1f, 1f)));
        assertFalse(RigGeometryUnits.isInsideBox(new RigBox(), v(0f, 0f, 0f)));
    }

    // ----------------------------------------------------------------------------------------------------- rays

    @Test
    void makingARayAndGoingAlongIt() {
        RigRay ray = new RigRay();
        RigGeometryUnits.makeRay(v(1f, 2f, 3f), v(0f, 5f, 0f), ray);
        near(1f, 2f, 3f, ray.origin);
        near(0f, 1f, 0f, ray.direction);
        Vector3f origin = new Vector3f();
        Vector3f direction = new Vector3f();
        RigGeometryUnits.breakRay(ray, origin, direction);
        near(1f, 2f, 3f, origin);
        near(0f, 1f, 0f, direction);
        Vector3f r = new Vector3f();
        RigGeometryUnits.rayAt(ray, 4f, r);
        near(1f, 6f, 3f, r);
        RigGeometryUnits.rayAt(ray, -1f, r);
        near(1f, 1f, 3f, r);
    }

    @Test
    void whereTwoRaysComeNearest() {
        Vector3f r = new Vector3f();
        FloatRef distance = new FloatRef();
        FloatRef ratioA = new FloatRef();
        FloatRef ratioB = new FloatRef();
        // along x through the middle, and along z through (3, 0, 0): they cross there
        RigGeometryUnits.intersectRay(
                ray(0f, 0f, 0f, 1f, 0f, 0f), ray(3f, 0f, -5f, 0f, 0f, 1f), r, distance, ratioA, ratioB);
        near(3f, 0f, 0f, r);
        assertEquals(0f, distance.value);
        assertEquals(3f, ratioA.value, EPS);
        assertEquals(5f, ratioB.value, EPS);
        // the second two higher: they pass two apart, and the answer is halfway between
        RigGeometryUnits.intersectRay(
                ray(0f, 0f, 0f, 1f, 0f, 0f), ray(3f, 2f, -5f, 0f, 0f, 1f), r, distance, ratioA, ratioB);
        near(3f, 1f, 0f, r);
        assertEquals(2f, distance.value, EPS);
        // behind where the first starts
        RigGeometryUnits.intersectRay(
                ray(0f, 0f, 0f, 1f, 0f, 0f), ray(-4f, 0f, 1f, 0f, 0f, 1f), r, distance, ratioA, ratioB);
        assertEquals(-4f, ratioA.value, EPS);
        assertEquals(-1f, ratioB.value, EPS);
        // side by side, three apart
        RigGeometryUnits.intersectRay(
                ray(0f, 0f, 0f, 1f, 0f, 0f), ray(2f, 3f, 0f, 1f, 0f, 0f), r, distance, ratioA, ratioB);
        assertEquals(3f, distance.value, EPS);
        assertEquals(0f, ratioA.value, EPS);
        assertEquals(-2f, ratioB.value, EPS);
    }

    @Test
    void whereARayMeetsAPlane() {
        Vector3f r = new Vector3f();
        FloatRef distance = new FloatRef();
        FloatRef ratio = new FloatRef();
        RigGeometryUnits.intersectPlane(ray(1f, 5f, 1f, 0f, -1f, 0f), v(0f, 2f, 0f), v(0f, 4f, 0f), r, distance, ratio);
        near(1f, 2f, 1f, r);
        assertEquals(3f, distance.value, EPS);
        assertEquals(3f, ratio.value, EPS);
        // behind it: a ratio below nothing, and still how far
        RigGeometryUnits.intersectPlane(ray(1f, 5f, 1f, 0f, 1f, 0f), v(0f, 2f, 0f), v(0f, 1f, 0f), r, distance, ratio);
        near(1f, 2f, 1f, r);
        assertEquals(-3f, ratio.value, EPS);
        assertEquals(3f, distance.value, EPS);
        // with no normal given the plane faces up
        RigGeometryUnits.intersectPlane(ray(1f, 5f, 1f, 0f, -1f, 0f), v(0f, 2f, 0f), v(0f, 0f, 0f), r, distance, ratio);
        near(1f, 2f, 1f, r);
        RigGeometryUnits.intersectPlane(ray(1f, 5f, 1f, 1f, 0f, 0f), v(0f, 2f, 0f), v(0f, 1f, 0f), r, distance, ratio);
        near(0f, 0f, 0f, r);
        assertEquals(0f, ratio.value);
    }

    @Test
    void aRayThroughATransform() {
        Trs t = new Trs();
        t.translation.set(0f, 5f, 0f);
        t.rotation.rotationY(QUARTER);
        t.scale.set(2f);
        RigRay r = new RigRay();
        RigGeometryUnits.transformRay(ray(1f, 0f, 0f, 1f, 0f, 0f), t, r);
        near(0f, 5f, -2f, r.origin);
        near(0f, 0f, -2f, r.direction);
    }

    // ------------------------------------------------------------------------------------------------- matrices

    @Test
    void matricesToAndFromTransformsAndVectors() {
        Trs t = new Trs();
        t.translation.set(1f, 2f, 3f);
        t.rotation.rotationY(QUARTER);
        t.scale.set(2f);
        Matrix4f m = new Matrix4f();
        RigGeometryUnits.matrixFromTransform(t, m);
        Vector3f origin = new Vector3f();
        Vector3f x = new Vector3f();
        Vector3f y = new Vector3f();
        Vector3f z = new Vector3f();
        RigGeometryUnits.matrixToVectors(m, origin, x, y, z);
        near(1f, 2f, 3f, origin);
        near(0f, 0f, -2f, x);
        near(0f, 2f, 0f, y);
        near(2f, 0f, 0f, z);
        Trs back = new Trs();
        RigGeometryUnits.matrixToTransform(m, back);
        near(1f, 2f, 3f, back.translation);
        near(2f, 2f, 2f, back.scale);
        near(0f, 0f, -1f, back.rotation.transform(v(1f, 0f, 0f)));
        Matrix4f made = new Matrix4f();
        RigGeometryUnits.matrixFromVectors(v(1f, 2f, 3f), v(0f, 0f, -2f), v(0f, 2f, 0f), v(2f, 0f, 0f), made);
        assertTrue(made.equals(m, 1e-5f), made + " and " + m);
    }

    @Test
    void matricesTogetherAndUndone() {
        Matrix4f move = new Matrix4f().translation(1f, 0f, 0f);
        Matrix4f turn = new Matrix4f().rotationY(QUARTER);
        Matrix4f r = new Matrix4f();
        // a then b: moved one along x, and then turned a quarter about y
        RigGeometryUnits.multiplyMatrices(move, turn, r);
        near(0f, 0f, -1f, r.transformPosition(v(0f, 0f, 0f)));
        RigGeometryUnits.multiplyMatrices(turn, move, r);
        near(1f, 0f, 0f, r.transformPosition(v(0f, 0f, 0f)));
        Matrix4f both = new Matrix4f(r);
        RigGeometryUnits.inverseMatrix(both, r);
        near(5f, 6f, 7f, r.transformPosition(both.transformPosition(v(5f, 6f, 7f))));
        RigGeometryUnits.inverseMatrix(new Matrix4f().scaling(0f), r);
        near(5f, 6f, 7f, r.transformPosition(v(5f, 6f, 7f)));
    }

    // -------------------------------------------------------------------------------------------------- colours

    @Test
    void coloursPartByPart() {
        RigColor r = new RigColor();
        RigGeometryUnits.makeColor(0.1f, 0.2f, 0.3f, 0.4f, r);
        assertEquals(new RigColor(0.1f, 0.2f, 0.3f, 0.4f), r);
        FloatRef red = new FloatRef();
        FloatRef green = new FloatRef();
        FloatRef blue = new FloatRef();
        FloatRef alpha = new FloatRef();
        RigGeometryUnits.breakColor(r, red, green, blue, alpha);
        assertEquals(0.1f, red.value);
        assertEquals(0.2f, green.value);
        assertEquals(0.3f, blue.value);
        assertEquals(0.4f, alpha.value);
        RigGeometryUnits.colorFromFloat(0.5f, r);
        assertEquals(new RigColor(0.5f, 0.5f, 0.5f, 1f), r);
        RigColor a = new RigColor(0.25f, 0.5f, 1f, 1f);
        RigColor b = new RigColor(0.5f, 0.25f, 0.5f, 0.5f);
        RigGeometryUnits.addColors(a, b, r);
        assertEquals(new RigColor(0.75f, 0.75f, 1.5f, 1.5f), r);
        RigGeometryUnits.subtractColors(a, b, r);
        assertEquals(new RigColor(-0.25f, 0.25f, 0.5f, 0.5f), r);
        RigGeometryUnits.multiplyColors(a, b, r);
        assertEquals(new RigColor(0.125f, 0.125f, 0.5f, 0.5f), r);
        RigGeometryUnits.lerpColors(a, b, 0.5f, r);
        assertEquals(new RigColor(0.375f, 0.375f, 0.75f, 0.75f), r);
        // and as the packed colour drawing takes
        assertEquals(0xff4080ff, new RigColor(0.25f, 0.5f, 1f, 1f).argb());
        assertEquals(new RigColor(0f, 1f, 0f, 1f), new RigColor().setArgb(0xff00ff00));
    }

    @Test
    void theNewTypesAreWrittenAsTextAndReadBack() {
        RigBox box = box(-1f, 0f, 2f, 3f, 2f, 8f);
        assertEquals(box, RigType.BOX.parse(RigType.BOX.format(box)));
        assertEquals(new RigBox(), RigType.BOX.parse(RigType.BOX.format(new RigBox())));
        RigRay ray = ray(1f, 2f, 3f, 0f, 1f, 0f);
        assertEquals(ray, RigType.RAY.parse(RigType.RAY.format(ray)));
        RigColor color = new RigColor(0.1f, 0.2f, 0.3f, 0.4f);
        assertEquals(color, RigType.COLOR.parse(RigType.COLOR.format(color)));
        Matrix4f matrix = new Matrix4f().translationRotateScale(v(1f, 2f, 3f), new Quaternionf().rotationY(1f), 2f);
        assertEquals(matrix, RigType.MATRIX.parse(RigType.MATRIX.format(matrix)));
        // and a register's own is written into, not shared
        RigBox copy = RigType.BOX.create();
        RigType.BOX.copy(copy, box);
        assertEquals(box, copy);
        assertNotSame(box, copy);
        assertTrue(RigType.BOX.same(box, copy));
    }
}

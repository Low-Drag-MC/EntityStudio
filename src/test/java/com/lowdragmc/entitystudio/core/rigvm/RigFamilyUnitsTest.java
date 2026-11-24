package com.lowdragmc.entitystudio.core.rigvm;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.rigvm.units.RigArrayUnits;
import com.lowdragmc.entitystudio.core.rigvm.units.RigCoreUnits;
import com.lowdragmc.entitystudio.core.rigvm.units.RigGenericUnits;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The families of nodes that are the same for any type: the array nodes and the generic ones. Each is asked for its
 * member for a type and that member's call is run on registers set up here, as a compiled graph would run it; a
 * family is tried on a type of each lane where the lane decides what it does.
 */
class RigFamilyUnitsTest {

    private enum Side {
        LEFT,
        RIGHT,
        MIDDLE
    }

    @BeforeAll
    static void nodes() {
        RigCoreUnits.ensureRegistered();
    }

    private static RigMemory memory(Object... objects) {
        return new RigMemory(new float[8], new int[8], objects, 0);
    }

    private static void run(String id, RigType<?> type, RigMemory memory, int... registers) {
        RigUnitInfo unit = RigUnits.resolve(id, List.of(type));
        assertNotNull(unit, id);
        unit.op().run(memory, registers, null);
    }

    private static RigArray floats(float... values) {
        RigArray array = new RigArray(RigType.FLOAT);
        for (float value : values) {
            array.addFloat(value);
        }
        return array;
    }

    private static RigArray ints(int... values) {
        RigArray array = new RigArray(RigType.INT);
        for (int value : values) {
            array.addInt(value);
        }
        return array;
    }

    private static RigArray texts(String... values) {
        RigArray array = new RigArray(RigType.STRING);
        for (String value : values) {
            array.add(value);
        }
        return array;
    }

    private static RigArray vectors(float... xs) {
        RigArray array = new RigArray(RigType.VECTOR3);
        for (float x : xs) {
            array.add(new Vector3f(x, 0f, 0f));
        }
        return array;
    }

    private static List<Float> list(RigArray array) {
        List<Float> values = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            values.add(
                    switch (array.elementType().lane()) {
                        case FLOAT -> array.getFloat(i);
                        case INT -> (float) array.getInt(i);
                        case OBJECT -> array.<Vector3f>get(i).x;
                    });
        }
        return values;
    }

    private static List<String> strings(RigArray array) {
        List<String> values = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            values.add(array.get(i));
        }
        return values;
    }

    // ------------------------------------------------------------------------------------------------- arrays

    @Test
    void howLongAnArrayIsAndWhetherItIsEmpty() {
        RigMemory m = memory(floats(1f, 2f, 3f), floats());
        run(RigArrayUnits.NUM, RigType.FLOAT, m, 0, 0);
        assertEquals(3, m.i[0]);
        run(RigArrayUnits.IS_EMPTY, RigType.FLOAT, m, 0, 1);
        assertEquals(0, m.i[1]);
        run(RigArrayUnits.IS_EMPTY, RigType.FLOAT, m, 1, 1);
        assertEquals(1, m.i[1]);
    }

    @Test
    void makingAnArrayALength() {
        RigMemory m = memory(floats(1f, 2f, 3f), vectors(1f, 2f));
        m.i[0] = 5;
        run(RigArrayUnits.SET_NUM, RigType.FLOAT, m, 0, 0);
        assertEquals(List.of(1f, 2f, 3f, 0f, 0f), list((RigArray) m.o[0]));
        m.i[0] = 1;
        run(RigArrayUnits.SET_NUM, RigType.FLOAT, m, 0, 0);
        assertEquals(List.of(1f), list((RigArray) m.o[0]));
        m.i[0] = -1;
        run(RigArrayUnits.SET_NUM, RigType.FLOAT, m, 0, 0);
        assertEquals(List.of(1f), list((RigArray) m.o[0]), "a length below nothing changes nothing");
        m.i[0] = RigArray.MAX_SIZE + 1;
        run(RigArrayUnits.SET_NUM, RigType.FLOAT, m, 0, 0);
        assertEquals(1, ((RigArray) m.o[0]).size(), "nor does one longer than an array may be");

        m.i[0] = 3;
        run(RigArrayUnits.SET_NUM, RigType.VECTOR3, m, 1, 0);
        assertEquals(List.of(1f, 2f, 0f), list((RigArray) m.o[1]));
        // and an element that comes back after being dropped is the type's nothing again, not what it was
        m.i[0] = 1;
        run(RigArrayUnits.SET_NUM, RigType.VECTOR3, m, 1, 0);
        m.i[0] = 2;
        run(RigArrayUnits.SET_NUM, RigType.VECTOR3, m, 1, 0);
        assertEquals(List.of(1f, 0f), list((RigArray) m.o[1]));
    }

    @Test
    void anArrayOfOneValueManyTimes() {
        RigMemory m = memory(floats(9f), vectors(), new Vector3f(4f, 0f, 0f), ints(), texts("x"), "arm");
        m.i[0] = 3;
        m.f[0] = 2.5f;
        run(RigArrayUnits.INIT, RigType.FLOAT, m, 0, 0, 0);
        assertEquals(List.of(2.5f, 2.5f, 2.5f), list((RigArray) m.o[0]));
        run(RigArrayUnits.INIT, RigType.VECTOR3, m, 1, 0, 2);
        assertEquals(List.of(4f, 4f, 4f), list((RigArray) m.o[1]));
        // each a value of its own, not the one object three times
        ((RigArray) m.o[1]).<Vector3f>get(0).x = 7f;
        assertEquals(List.of(7f, 4f, 4f), list((RigArray) m.o[1]));
        assertEquals(4f, ((Vector3f) m.o[2]).x);
        m.i[1] = 6;
        run(RigArrayUnits.INIT, RigType.INT, m, 3, 0, 1);
        assertEquals(List.of(6f, 6f, 6f), list((RigArray) m.o[3]));
        m.i[0] = 2;
        run(RigArrayUnits.INIT, RigType.STRING, m, 4, 0, 5);
        assertEquals(List.of("arm", "arm"), strings((RigArray) m.o[4]));
    }

    @Test
    void puttingAnElementInAndTakingOneOut() {
        RigMemory m = memory(floats(1f, 2f, 3f), vectors(1f, 2f, 3f), new Vector3f(9f, 0f, 0f));
        m.f[0] = 9f;
        m.i[0] = 1;
        run(RigArrayUnits.INSERT, RigType.FLOAT, m, 0, 0, 0);
        assertEquals(List.of(1f, 9f, 2f, 3f), list((RigArray) m.o[0]));
        m.i[0] = -1;
        run(RigArrayUnits.INSERT, RigType.FLOAT, m, 0, 0, 0);
        assertEquals(List.of(1f, 9f, 2f, 9f, 3f), list((RigArray) m.o[0]), "before the last, counted from the end");
        m.i[0] = 99;
        run(RigArrayUnits.INSERT, RigType.FLOAT, m, 0, 0, 0);
        assertEquals(List.of(1f, 9f, 2f, 9f, 3f, 9f), list((RigArray) m.o[0]), "past the end is the end");
        m.i[0] = -99;
        run(RigArrayUnits.INSERT, RigType.FLOAT, m, 0, 0, 0);
        assertEquals(9f, list((RigArray) m.o[0]).get(0), "and before the start is the start");

        m.i[0] = 0;
        run(RigArrayUnits.INSERT, RigType.VECTOR3, m, 1, 0, 2);
        assertEquals(List.of(9f, 1f, 2f, 3f), list((RigArray) m.o[1]));
        ((Vector3f) m.o[2]).x = 5f;
        assertEquals(9f, ((RigArray) m.o[1]).<Vector3f>get(0).x, "a copy went in");

        m.i[0] = 1;
        run(RigArrayUnits.REMOVE, RigType.VECTOR3, m, 1, 0);
        assertEquals(List.of(9f, 2f, 3f), list((RigArray) m.o[1]));
        m.i[0] = -1;
        run(RigArrayUnits.REMOVE, RigType.VECTOR3, m, 1, 0);
        assertEquals(List.of(9f, 2f), list((RigArray) m.o[1]));
        m.i[0] = 7;
        run(RigArrayUnits.REMOVE, RigType.VECTOR3, m, 1, 0);
        assertEquals(List.of(9f, 2f), list((RigArray) m.o[1]), "an index that is no element changes nothing");
        // what was taken out and put back is nothing left over from before
        m.i[0] = 2;
        run(RigArrayUnits.INSERT, RigType.VECTOR3, m, 1, 0, 2);
        assertEquals(List.of(9f, 2f, 5f), list((RigArray) m.o[1]));
    }

    @Test
    void anArrayEndForEnd() {
        RigMemory m = memory(floats(1f, 2f, 3f, 4f), vectors(1f, 2f, 3f), texts("a", "b"));
        run(RigArrayUnits.REVERSE, RigType.FLOAT, m, 0);
        assertEquals(List.of(4f, 3f, 2f, 1f), list((RigArray) m.o[0]));
        run(RigArrayUnits.REVERSE, RigType.VECTOR3, m, 1);
        assertEquals(List.of(3f, 2f, 1f), list((RigArray) m.o[1]));
        run(RigArrayUnits.REVERSE, RigType.STRING, m, 2);
        assertEquals(List.of("b", "a"), strings((RigArray) m.o[2]));
    }

    @Test
    void whereAValueIsInAnArray() {
        RigMemory m =
                memory(floats(1f, 2f, 2f), ints(4, 5), vectors(1f, 2f), new Vector3f(2f, 0f, 0f), texts("a", "b"), "b");
        m.f[0] = 2f;
        run(RigArrayUnits.FIND, RigType.FLOAT, m, 0, 0, 0, 1);
        assertEquals(1, m.i[0], "the first of them");
        assertEquals(1, m.i[1]);
        m.f[0] = 7f;
        run(RigArrayUnits.FIND, RigType.FLOAT, m, 0, 0, 0, 1);
        assertEquals(-1, m.i[0]);
        assertEquals(0, m.i[1]);
        m.i[2] = 5;
        run(RigArrayUnits.FIND, RigType.INT, m, 1, 2, 0, 1);
        assertEquals(1, m.i[0]);
        // a vector is found by its value, not by being the same object
        run(RigArrayUnits.FIND, RigType.VECTOR3, m, 2, 3, 0, 1);
        assertEquals(1, m.i[0]);
        run(RigArrayUnits.FIND, RigType.STRING, m, 4, 5, 0, 1);
        assertEquals(1, m.i[0]);
    }

    @Test
    void oneArrayAfterAnotherAndACopyOfOne() {
        RigMemory m = memory(floats(1f, 2f), floats(3f), floats(9f, 9f, 9f), vectors(1f), vectors(2f));
        run(RigArrayUnits.APPEND, RigType.FLOAT, m, 0, 1);
        assertEquals(List.of(1f, 2f, 3f), list((RigArray) m.o[0]));
        run(RigArrayUnits.CLONE, RigType.FLOAT, m, 0, 2);
        assertEquals(List.of(1f, 2f, 3f), list((RigArray) m.o[2]));
        assertNotSame(m.o[0], m.o[2]);
        run(RigArrayUnits.APPEND, RigType.VECTOR3, m, 3, 4);
        assertEquals(List.of(1f, 2f), list((RigArray) m.o[3]));
        ((RigArray) m.o[4]).<Vector3f>get(0).x = 8f;
        assertEquals(List.of(1f, 2f), list((RigArray) m.o[3]), "copies went in");

        RigArray full = new RigArray(RigType.FLOAT);
        full.resize(RigArray.MAX_SIZE - 1);
        RigMemory limit = memory(full, floats(1f, 2f));
        run(RigArrayUnits.APPEND, RigType.FLOAT, limit, 0, 1);
        assertEquals(RigArray.MAX_SIZE - 1, full.size(), "the two together are too long: nothing is added");
    }

    @Test
    void theValuesOfTwoArraysTakenTogether() {
        RigMemory m = memory(
                floats(1f, 2f, 2f, 3f),
                floats(3f, 4f, 4f, 1f),
                floats(7f),
                vectors(1f, 2f),
                vectors(2f, 5f),
                vectors());
        // those in both, each once, in the first's order
        run(RigArrayUnits.INTERSECTION, RigType.FLOAT, m, 0, 1, 2);
        assertEquals(List.of(1f, 3f), list((RigArray) m.o[2]));
        // those in one and not the other: the first's, then the second's
        run(RigArrayUnits.DIFFERENCE, RigType.FLOAT, m, 0, 1, 2);
        assertEquals(List.of(2f, 4f), list((RigArray) m.o[2]));
        assertEquals(List.of(1f, 2f, 2f, 3f), list((RigArray) m.o[0]), "neither changes what it is given");
        // every value of either, each once: its own first
        run(RigArrayUnits.UNION, RigType.FLOAT, m, 0, 1);
        assertEquals(List.of(1f, 2f, 3f, 4f), list((RigArray) m.o[0]));

        run(RigArrayUnits.INTERSECTION, RigType.VECTOR3, m, 3, 4, 5);
        assertEquals(List.of(2f), list((RigArray) m.o[5]));
        run(RigArrayUnits.DIFFERENCE, RigType.VECTOR3, m, 3, 4, 5);
        assertEquals(List.of(1f, 5f), list((RigArray) m.o[5]));
        run(RigArrayUnits.UNION, RigType.VECTOR3, m, 3, 4);
        assertEquals(List.of(1f, 2f, 5f), list((RigArray) m.o[3]));
    }

    // ---------------------------------------------------------------------------------------- for any type

    @Test
    void whetherTwoValuesAreTheSame() {
        RigMemory m = memory(
                new Vector3f(1f, 2f, 3f),
                new Vector3f(1f, 2f, 3f),
                new Vector3f(1f, 2f, 4f),
                floats(1f, 2f),
                floats(1f, 2f),
                floats(2f, 1f),
                "arm",
                "arm",
                "leg");
        m.f[0] = 0.5f;
        m.f[1] = 0.5f;
        m.f[2] = 0.25f;
        run(RigGenericUnits.EQUALS, RigType.FLOAT, m, 0, 1, 0);
        assertEquals(1, m.i[0]);
        run(RigGenericUnits.EQUALS, RigType.FLOAT, m, 0, 2, 0);
        assertEquals(0, m.i[0]);
        run(RigGenericUnits.NOT_EQUALS, RigType.FLOAT, m, 0, 2, 0);
        assertEquals(1, m.i[0]);

        m.i[1] = 3;
        m.i[2] = 3;
        m.i[3] = 4;
        run(RigGenericUnits.EQUALS, RigType.INT, m, 1, 2, 0);
        assertEquals(1, m.i[0]);
        run(RigGenericUnits.NOT_EQUALS, RigType.INT, m, 1, 3, 0);
        assertEquals(1, m.i[0]);
        run(RigGenericUnits.NOT_EQUALS, RigType.INT, m, 1, 2, 0);
        assertEquals(0, m.i[0]);

        // by value: two vectors that are not one object
        run(RigGenericUnits.EQUALS, RigType.VECTOR3, m, 0, 1, 0);
        assertEquals(1, m.i[0]);
        run(RigGenericUnits.EQUALS, RigType.VECTOR3, m, 0, 2, 0);
        assertEquals(0, m.i[0]);
        RigType<RigArray> numbers = RigType.arrayOf(RigType.FLOAT);
        run(RigGenericUnits.EQUALS, numbers, m, 3, 4, 0);
        assertEquals(1, m.i[0]);
        run(RigGenericUnits.EQUALS, numbers, m, 3, 5, 0);
        assertEquals(0, m.i[0], "the same elements in another order are another array");
        run(RigGenericUnits.EQUALS, RigType.STRING, m, 6, 7, 0);
        assertEquals(1, m.i[0]);
        run(RigGenericUnits.NOT_EQUALS, RigType.STRING, m, 6, 8, 0);
        assertEquals(1, m.i[0]);
    }

    @Test
    void vectorsRotationsTransformsAndColoursAreTheSameWhenNearEnough() {
        Quaternionf turn = new Quaternionf().rotationY(1f);
        com.lowdragmc.entitystudio.core.ik.Trs here = new com.lowdragmc.entitystudio.core.ik.Trs();
        com.lowdragmc.entitystudio.core.ik.Trs there = new com.lowdragmc.entitystudio.core.ik.Trs();
        here.rotation.set(turn);
        there.rotation.set(-turn.x, -turn.y, -turn.z, -turn.w);
        there.translation.set(0.00005f, 0f, 0f);
        RigMemory m = memory(
                new Vector3f(0f, 0f, 0f),
                new Vector3f(-0f, -0f, -0f),
                new Vector3f(0.00009f, 0f, 0f),
                new Vector3f(0.00011f, 0f, 0f),
                turn,
                new Quaternionf(-turn.x, -turn.y, -turn.z, -turn.w),
                new Quaternionf().rotationY(1.001f),
                here,
                there,
                new RigColor(1f, 0f, 0f, 1f),
                new RigColor(1f, 0.00005f, 0f, 1f),
                new RigColor(1f, 0.0002f, 0f, 1f),
                new Vector2f(1f, 2f),
                new Vector2f(1.00005f, 2f),
                new Vector2f(1f, 2.001f));
        // nothing and minus nothing are one number
        run(RigGenericUnits.EQUALS, RigType.VECTOR3, m, 0, 1, 0);
        assertEquals(1, m.i[0]);
        run(RigGenericUnits.EQUALS, RigType.VECTOR3, m, 0, 2, 0);
        assertEquals(1, m.i[0], "within a ten-thousandth");
        run(RigGenericUnits.EQUALS, RigType.VECTOR3, m, 0, 3, 0);
        assertEquals(0, m.i[0], "and not beyond it");
        run(RigGenericUnits.NOT_EQUALS, RigType.VECTOR3, m, 0, 2, 0);
        assertEquals(0, m.i[0]);
        // a rotation and the same with every number the other way turn the same
        run(RigGenericUnits.EQUALS, RigType.QUAT, m, 4, 5, 0);
        assertEquals(1, m.i[0]);
        run(RigGenericUnits.EQUALS, RigType.QUAT, m, 4, 6, 0);
        assertEquals(0, m.i[0]);
        run(RigGenericUnits.EQUALS, RigType.TRANSFORM, m, 7, 8, 0);
        assertEquals(1, m.i[0]);
        run(RigGenericUnits.EQUALS, RigType.COLOR, m, 9, 10, 0);
        assertEquals(1, m.i[0]);
        run(RigGenericUnits.EQUALS, RigType.COLOR, m, 9, 11, 0);
        assertEquals(0, m.i[0]);
        run(RigGenericUnits.EQUALS, RigType.VECTOR2, m, 12, 13, 0);
        assertEquals(1, m.i[0]);
        run(RigGenericUnits.EQUALS, RigType.VECTOR2, m, 12, 14, 0);
        assertEquals(0, m.i[0]);

        // looked for in an array, a value is found only as exactly itself, nothing and minus nothing still being one
        RigArray places = new RigArray(RigType.VECTOR3);
        places.add(new Vector3f(1f, 0f, 0f));
        places.add(new Vector3f(-1f, -0f, -0f));
        RigMemory find = memory(places, new Vector3f(-1f, 0f, 0f), new Vector3f(1.00005f, 0f, 0f));
        run(RigArrayUnits.FIND, RigType.VECTOR3, find, 0, 1, 0, 1);
        assertEquals(1, find.i[0]);
        run(RigArrayUnits.FIND, RigType.VECTOR3, find, 0, 2, 0, 1);
        assertEquals(-1, find.i[0], "near is not found");
        assertTrue(RigType.MATRIX.same(new Matrix4f().m30(0f), new Matrix4f().m30(-0f)));
        assertFalse(RigType.MATRIX.same(new Matrix4f(), new Matrix4f().m30(1f)));
        RigBox box = new RigBox();
        RigBox other = new RigBox();
        other.min.set(-0f, 0f, 0f);
        assertTrue(RigType.BOX.same(box, other));
        other.valid = true;
        assertFalse(RigType.BOX.same(box, other));
        RigRay ray = new RigRay();
        RigRay beside = new RigRay();
        beside.origin.set(-0f, 0f, 0f);
        assertTrue(RigType.RAY.same(ray, beside));
        beside.direction.set(0f, 0f, 2f);
        ray.direction.set(0f, 0f, 1f);
        assertFalse(RigType.RAY.same(ray, beside));
    }

    @Test
    void transformsAreTheSameWhenTheirPartsAre() {
        com.lowdragmc.entitystudio.core.ik.Trs a = new com.lowdragmc.entitystudio.core.ik.Trs();
        com.lowdragmc.entitystudio.core.ik.Trs b = new com.lowdragmc.entitystudio.core.ik.Trs();
        a.translation.set(1f, 2f, 3f);
        b.translation.set(1f, 2f, 3f);
        RigMemory m = memory(a, b);
        run(RigGenericUnits.EQUALS, RigType.TRANSFORM, m, 0, 1, 0);
        assertEquals(1, m.i[0]);
        b.scale.set(2f);
        run(RigGenericUnits.EQUALS, RigType.TRANSFORM, m, 0, 1, 0);
        assertEquals(0, m.i[0]);
    }

    @Test
    void aValueHeldToBeHandedOn() {
        RigMemory m = memory(new Vector3f(1f, 2f, 3f), new Vector3f(), "arm", null);
        m.f[0] = 0.5f;
        run(RigGenericUnits.CONSTANT, RigType.FLOAT, m, 0, 1);
        assertEquals(0.5f, m.f[1]);
        m.i[0] = 7;
        run(RigGenericUnits.CONSTANT, RigType.INT, m, 0, 1);
        assertEquals(7, m.i[1]);
        run(RigGenericUnits.CONSTANT, RigType.VECTOR3, m, 0, 1);
        assertEquals(new Vector3f(1f, 2f, 3f), m.o[1]);
        assertNotSame(m.o[0], m.o[1], "a register's own object is written into, not replaced");
        run(RigGenericUnits.CONSTANT, RigType.STRING, m, 2, 3);
        assertEquals("arm", m.o[3]);
    }

    @Test
    void aValueAsTextAndTextAsAValue() {
        RigMemory m = memory(null, new Vector3f(1f, 2.5f, -3f), "4, 5, 6", new Vector3f(), "seven", "RIGHT", "true");
        m.f[0] = 1.5f;
        run(RigGenericUnits.TO_STRING, RigType.FLOAT, m, 0, 0);
        assertEquals("1.5", m.o[0]);
        m.i[0] = 42;
        run(RigGenericUnits.TO_STRING, RigType.INT, m, 0, 0);
        assertEquals("42", m.o[0]);
        m.i[0] = 1;
        run(RigGenericUnits.TO_STRING, RigType.BOOL, m, 0, 0);
        assertEquals("true", m.o[0]);
        RigType<Side> side = RigType.enumOf(Side.class);
        run(RigGenericUnits.TO_STRING, side, m, 0, 0);
        assertEquals("RIGHT", m.o[0]);
        run(RigGenericUnits.TO_STRING, RigType.VECTOR3, m, 1, 0);
        assertEquals("1, 2.5, -3", m.o[0]);

        run(RigGenericUnits.FROM_STRING, RigType.VECTOR3, m, 2, 3);
        assertEquals(new Vector3f(4f, 5f, 6f), m.o[3]);
        run(RigGenericUnits.FROM_STRING, RigType.VECTOR3, m, 4, 3);
        assertEquals(new Vector3f(), m.o[3], "text that is no vector is the type's nothing");
        m.o[0] = "2.25";
        run(RigGenericUnits.FROM_STRING, RigType.FLOAT, m, 0, 1);
        assertEquals(2.25f, m.f[1]);
        run(RigGenericUnits.FROM_STRING, RigType.FLOAT, m, 4, 1);
        assertEquals(0f, m.f[1]);
        run(RigGenericUnits.FROM_STRING, side, m, 5, 2);
        assertEquals(Side.RIGHT.ordinal(), m.i[2]);
        run(RigGenericUnits.FROM_STRING, RigType.BOOL, m, 6, 2);
        assertEquals(1, m.i[2]);
        m.o[0] = "12";
        run(RigGenericUnits.FROM_STRING, RigType.INT, m, 0, 2);
        assertEquals(12, m.i[2]);

        // a type with no way of being written has no such node, and says so: a pose, and an array of poses, which
        // has text only when what it is an array of has
        RigType<?> pose = com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigPose.TYPE;
        for (RigType<?> textless : List.of(pose, RigType.arrayOf(pose))) {
            assertFalse(textless.hasText(), textless.id());
            assertThrows(
                    IllegalArgumentException.class,
                    () -> RigUnits.resolve(RigGenericUnits.TO_STRING, List.of(textless)));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> RigUnits.resolve(RigGenericUnits.FROM_STRING, List.of(textless)));
        }
        assertTrue(RigType.arrayOf(RigType.FLOAT).hasText());
    }

    @Test
    void anEnumAsItsNumberAndANumberAsAnEnum() {
        RigType<Side> side = RigType.enumOf(Side.class);
        RigMemory m = memory();
        m.i[0] = Side.MIDDLE.ordinal();
        run(RigGenericUnits.ENUM_TO_INT, side, m, 0, 1);
        assertEquals(2, m.i[1]);
        m.i[0] = 1;
        run(RigGenericUnits.INT_TO_ENUM, side, m, 0, 1);
        assertEquals(Side.RIGHT.ordinal(), m.i[1]);
        m.i[0] = 9;
        run(RigGenericUnits.INT_TO_ENUM, side, m, 0, 1);
        assertEquals(Side.LEFT.ordinal(), m.i[1], "a number that is none of them is the first");
        m.i[0] = -1;
        run(RigGenericUnits.INT_TO_ENUM, side, m, 0, 1);
        assertEquals(Side.LEFT.ordinal(), m.i[1]);
        assertThrows(
                IllegalArgumentException.class,
                () -> RigUnits.resolve(RigGenericUnits.ENUM_TO_INT, List.of(RigType.FLOAT)));
    }
}

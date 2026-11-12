package com.lowdragmc.entitystudio.core.statetree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PropertyObjectHolder;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PropertyObjectInstanced;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PropertyObjectInstancedWithB;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PropertyStruct;
import org.junit.jupiter.api.Test;

/**
 * <b>Unreal's {@code StateTreePropertyPathTest.cpp}, ported</b> ({@code ue-test-suite.md} §3.8). Unreal checks the kind and the
 * memory address of each "indirection" a path resolves to; Java resolves to fields and reads values, so those checks become
 * the number of steps, the classes a path goes through and the value read at its end.
 */
class StateTreePropertyPathTest extends StateTreeTestBase {

    private static final StateTreePropertyAccess.Layout OBJECT =
            new StateTreePropertyAccess.ClassLayout(PropertyObjectHolder.class);

    /** PP-01 {@code System.StateTree.PropertyPath.Offset}. */
    @Test
    void pp01_offset() {
        PropertyBindingPath path = PropertyBindingPath.parse(null, "structB.b");
        assertNotNull(path, "Parsing path should succeeed");
        assertEquals(2, path.segments().size(), "Should have 2 path segments");
        StringBuilder errors = new StringBuilder();
        StateTreePropertyAccess.ResolvedPath resolved = StateTreePropertyAccess.resolve(
                new StateTreePropertyAccess.ClassLayout(PropertyStruct.class), path, errors);
        assertNotNull(resolved, "Resolve path should succeeed");
        assertEquals(0, errors.length(), "Should have no resolve errors");
        assertEquals(2, resolved.steps().size());
        assertEquals(int.class, resolved.leafType().type());
    }

    /** PP-02 {@code System.StateTree.PropertyPath.ParseFail}. */
    @Test
    void pp02_parseFail() {
        assertNotNull(PropertyBindingPath.parse(null, ""), "empty is valid");
        assertNull(PropertyBindingPath.parse(null, "StructB.[0]B"));
        assertNull(PropertyBindingPath.parse(null, "StructB..NoThere"));
        assertNull(PropertyBindingPath.parse(null, "."));
        assertNull(PropertyBindingPath.parse(null, "StructB..B"));
    }

    /** Ours: the corners of Unreal's parser ({@code PropertyBindingPath.cpp:18-88}) that its tests do not reach. */
    @Test
    void parseAsUnrealDoes() {
        PropertyBindingPath trailing = PropertyBindingPath.parse(null, "A[1]B");
        assertNotNull(trailing, "what follows the ] is ignored");
        assertEquals(
                new PropertyBindingPath.Segment("A", 1), trailing.segments().get(0));
        PropertyBindingPath notNumber = PropertyBindingPath.parse(null, "A[x]");
        assertNotNull(notNumber, "an index that is no number reads as 0");
        assertEquals(0, notNumber.segments().get(0).arrayIndex());
        PropertyBindingPath open = PropertyBindingPath.parse(null, "A[");
        assertNotNull(open, "without both brackets it is all name");
        assertEquals("A[", open.segments().get(0).name());
        assertNull(PropertyBindingPath.parse(null, "A[-1]"), "negative");
        assertNull(PropertyBindingPath.parse(null, "[0]"), "no name");
        assertNull(PropertyBindingPath.parse(null, "A[]"), "no index");
        assertEquals(
                new PropertyBindingPath.Segment("A", 12),
                PropertyBindingPath.parse(null, "A[12]").segments().get(0));
    }

    /** PP-03 {@code System.StateTree.PropertyPath.OffsetFail}. */
    @Test
    void pp03_offsetFail() {
        PropertyBindingPath path = PropertyBindingPath.parse(null, "structB.q");
        assertNotNull(path);
        assertEquals(2, path.segments().size());
        StringBuilder errors = new StringBuilder();
        assertNull(
                StateTreePropertyAccess.resolve(
                        new StateTreePropertyAccess.ClassLayout(PropertyStruct.class), path, errors),
                "Resolve path should not succeeed");
        assertTrue(errors.length() > 0, "Should have errors");
    }

    /** PP-04 {@code System.StateTree.PropertyPath.Object}. */
    @Test
    void pp04_object() {
        PropertyBindingPath path = PropertyBindingPath.parse(null, "instancedObject.a");
        assertNotNull(path);
        assertEquals(2, path.segments().size());
        PropertyObjectHolder object = new PropertyObjectHolder();
        object.instancedObject = new PropertyObjectInstanced();
        PropertyBindingPath updated =
                StateTreePropertyAccess.updateSegmentsFromValue(OBJECT, object, path, new StringBuilder());
        assertNotNull(updated, "Update instance types should succeeed");
        assertEquals(PropertyObjectInstanced.class, updated.segments().get(0).instanceType());
        assertNull(updated.segments().get(1).instanceType());
    }

    /** PP-05 {@code System.StateTree.PropertyPath.WrongObject}. */
    @Test
    void pp05_wrongObject() {
        PropertyBindingPath path = PropertyBindingPath.parse(null, "instancedObject.b");
        assertNotNull(path);
        assertEquals(2, path.segments().size());
        PropertyObjectHolder object = new PropertyObjectHolder();

        object.instancedObject = new PropertyObjectInstancedWithB();
        StringBuilder errors = new StringBuilder();
        StateTreePropertyAccess.ResolvedPath resolved =
                StateTreePropertyAccess.resolveWithValue(OBJECT, object, path, errors);
        assertNotNull(resolved, "Resolve path should succeeed: " + errors);
        assertEquals(2, resolved.steps().size());
        assertEquals(
                PropertyObjectInstancedWithB.class,
                resolved.steps().get(1).field().getDeclaringClass(),
                "the field is found in the class of the object there");
        assertEquals(0, errors.length(), "Should not have error");
        PropertyBindingPath updated =
                StateTreePropertyAccess.updateSegmentsFromValue(OBJECT, object, path, new StringBuilder());
        assertNotNull(updated);
        assertEquals(
                PropertyObjectInstancedWithB.class, updated.segments().get(0).instanceType());

        object.instancedObject = new PropertyObjectInstanced();
        errors = new StringBuilder();
        assertNull(StateTreePropertyAccess.resolveWithValue(OBJECT, object, path, errors), "Resolve path should fail");
        assertTrue(errors.length() > 0, "Should have error");
        // ours: from types alone the declared class has no b either
        assertNull(StateTreePropertyAccess.resolve(OBJECT, path, new StringBuilder()));
    }

    /** PP-06 {@code System.StateTree.PropertyPath.Array}. */
    @Test
    void pp06_array() {
        PropertyBindingPath path = PropertyBindingPath.parse(null, "arrayOfInts[1]");
        assertNotNull(path);
        assertEquals(1, path.segments().size());
        PropertyObjectHolder object = new PropertyObjectHolder();
        object.arrayOfInts.add(42);
        object.arrayOfInts.add(123);
        StringBuilder errors = new StringBuilder();
        StateTreePropertyAccess.ResolvedPath resolved =
                StateTreePropertyAccess.resolveWithValue(OBJECT, object, path, errors);
        assertNotNull(resolved, "Resolve path should succeeed");
        assertEquals(0, errors.length());
        assertEquals(1, resolved.steps().get(0).arrayIndex(), "an index into the list");
        assertEquals(123, StateTreePropertyAccess.get(object, resolved), "Value should be 123");
    }

    /** PP-07 {@code System.StateTree.PropertyPath.ArrayInvalidIndex}. */
    @Test
    void pp07_arrayInvalidIndex() {
        PropertyBindingPath path = PropertyBindingPath.parse(null, "arrayOfInts[123]");
        assertNotNull(path, "parsing does not check bounds");
        assertEquals(1, path.segments().size());
        PropertyObjectHolder object = new PropertyObjectHolder();
        object.arrayOfInts.add(42);
        object.arrayOfInts.add(123);
        StringBuilder errors = new StringBuilder();
        assertNull(StateTreePropertyAccess.resolveWithValue(OBJECT, object, path, errors), "Resolve path should fail");
        assertTrue(errors.toString().contains("out of range"), errors.toString());
    }

    /** PP-08 {@code System.StateTree.PropertyPath.ArrayOfStructs}. */
    @Test
    void pp08_arrayOfStructs() {
        PropertyBindingPath path1 = PropertyBindingPath.parse(null, "arrayOfStruct[0].b");
        PropertyBindingPath path2 = PropertyBindingPath.parse(null, "arrayOfStruct[2].structB.b");
        assertNotNull(path1);
        assertNotNull(path2);
        PropertyObjectHolder object = new PropertyObjectHolder();
        object.arrayOfStruct.add(new PropertyStruct(0, 3));
        object.arrayOfStruct.add(new PropertyStruct());
        PropertyStruct third = new PropertyStruct();
        third.structB.b = 42;
        object.arrayOfStruct.add(third);

        StringBuilder errors = new StringBuilder();
        StateTreePropertyAccess.ResolvedPath resolved1 =
                StateTreePropertyAccess.resolveWithValue(OBJECT, object, path1, errors);
        assertNotNull(resolved1, "Resolve path1 should succeeed");
        assertEquals(0, errors.length());
        assertEquals(2, resolved1.steps().size());
        assertEquals(3, StateTreePropertyAccess.get(object, resolved1), "Value should be 3");

        StateTreePropertyAccess.ResolvedPath resolved2 =
                StateTreePropertyAccess.resolveWithValue(OBJECT, object, path2, errors);
        assertNotNull(resolved2, "Resolve path2 should succeeed");
        assertEquals(0, errors.length());
        assertEquals(3, resolved2.steps().size());
        assertEquals(42, StateTreePropertyAccess.get(object, resolved2), "Value should be 42");
        PropertyBindingPath updated =
                StateTreePropertyAccess.updateSegmentsFromValue(OBJECT, object, path2, new StringBuilder());
        assertNotNull(updated);
        for (PropertyBindingPath.Segment segment : updated.segments()) {
            assertNull(segment.instanceType(), "structs held by value give no instance class");
        }
    }

    /** PP-09 {@code System.StateTree.PropertyPath.ArrayOfInstancedObjects} (instanced structs, despite the name). */
    @Test
    void pp09_arrayOfInstancedObjects() {
        PropertyBindingPath path = PropertyBindingPath.parse(null, "arrayOfInstancedStructs[0].b");
        assertNotNull(path);
        PropertyStruct struct = new PropertyStruct();
        struct.b = 123;
        PropertyObjectHolder object = new PropertyObjectHolder();
        object.arrayOfInstancedStructs.add(StateTreeStructs.copy(struct));

        // ours: before the classes are remembered, types alone cannot see into an Object
        assertNull(StateTreePropertyAccess.resolve(OBJECT, path, new StringBuilder()));

        PropertyBindingPath updated =
                StateTreePropertyAccess.updateSegmentsFromValue(OBJECT, object, path, new StringBuilder());
        assertNotNull(updated, "Update instance types should succeeed");
        assertEquals(2, updated.segments().size());
        assertEquals(PropertyStruct.class, updated.segments().get(0).instanceType());
        assertNull(updated.segments().get(1).instanceType());

        StringBuilder errors = new StringBuilder();
        StateTreePropertyAccess.ResolvedPath typesOnly = StateTreePropertyAccess.resolve(OBJECT, updated, errors);
        assertNotNull(typesOnly, "Resolve path should succeeed from the remembered class");
        assertEquals(0, errors.length());

        StateTreePropertyAccess.ResolvedPath withValue =
                StateTreePropertyAccess.resolveWithValue(OBJECT, object, updated, errors);
        assertNotNull(withValue);
        assertEquals(0, errors.length());
        assertEquals(123, StateTreePropertyAccess.get(object, withValue), "Value should be 123");
    }
}

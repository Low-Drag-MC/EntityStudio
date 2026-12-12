package com.lowdragmc.entitystudio.gui.editor.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What the gizmo does to several selected objects: each moved, turned and scaled about the active object. */
class SelectionTransformTest {

    private static final float EPS = 1.0e-4f;

    /** A root, {@code a} at (1, 0, 0), and a turned parent at (0, 0, 5) holding {@code b} at its (2, 0, 0). */
    private static ESObject[] tree() {
        ESObject root = new ESObject("Root");
        ESObject a = new ESObject("A");
        ESObject parent = new ESObject("Parent");
        ESObject b = new ESObject("B");
        root.addChild(a);
        root.addChild(parent);
        parent.addChild(b);
        PrefabInstance.in(ESAssets.NONE).editor(true).adopt(root);
        a.transform().localPosition().set(1f, 0f, 0f);
        parent.transform().localPosition().set(0f, 0f, 5f);
        parent.transform().localRotation(new Quaternionf().rotateY((float) Math.toRadians(90)));
        b.transform().localPosition().set(2f, 0f, 0f);
        return new ESObject[] {a, b};
    }

    private static void assertNear(Vector3f expected, Vector3f actual, String what) {
        assertTrue(expected.distance(actual) < EPS, what + ": expected " + expected + ", was " + actual);
    }

    @Test
    @DisplayName("a move moves each by the same amount in the world, under a turned parent too")
    void move() {
        ESObject[] objects = tree();
        ESObject a = objects[0], b = objects[1];
        Vector3f bWas = b.transform().position();
        var group = new SelectionTransform(b, () -> List.of(a, b));
        group.begin();
        group.position(new Vector3f(bWas).add(0f, 3f, 1f));
        group.end();
        assertNear(new Vector3f(1f, 3f, 1f), a.transform().position(), "a");
        assertNear(new Vector3f(bWas).add(0f, 3f, 1f), b.transform().position(), "b");
    }

    @Test
    @DisplayName("a turn turns each about the active object, which only turns in place")
    void turn() {
        ESObject[] objects = tree();
        ESObject a = objects[0], b = objects[1];
        Vector3f pivot = b.transform().position();
        Quaternionf aWas = a.transform().rotation();
        var group = new SelectionTransform(b, () -> List.of(a, b));
        Quaternionf quarter = new Quaternionf().rotateY((float) Math.toRadians(90));
        group.begin();
        group.rotation(new Quaternionf(quarter).mul(b.transform().rotation()));
        group.end();
        assertNear(pivot, b.transform().position(), "the active object stays where it is");
        Vector3f expected =
                quarter.transform(new Vector3f(1f, 0f, 0f).sub(pivot)).add(pivot);
        assertNear(expected, a.transform().position(), "a swung round the pivot");
        Quaternionf aNow = a.transform().rotation();
        Quaternionf aExpected = new Quaternionf(quarter).mul(aWas);
        assertTrue(Math.abs(aNow.dot(aExpected)) > 1f - EPS, "a turned by the quarter as well: " + aNow);
    }

    @Test
    @DisplayName("a scale scales each by the active object's factor, and spreads them from it")
    void scale() {
        ESObject[] objects = tree();
        ESObject a = objects[0], b = objects[1];
        a.transform().localScale(new Vector3f(1f, 3f, 1f));
        Vector3f pivot = b.transform().position();
        Vector3f aWas = a.transform().position();
        var group = new SelectionTransform(b, () -> List.of(a, b));
        group.begin();
        group.localScale(new Vector3f(2f, 2f, 2f));
        group.end();
        assertEquals(new Vector3f(2f, 2f, 2f), b.transform().localScale(), "the active object takes the new scale");
        assertNear(new Vector3f(2f, 6f, 2f), a.transform().localScale(), "a: its own scale times the factor");
        assertNear(
                new Vector3f(aWas).sub(pivot).mul(2f).add(pivot), a.transform().position(), "a twice as far");
        assertNear(pivot, b.transform().position(), "the active object stays where it is");
    }

    @Test
    @DisplayName("every frame of a drag is measured from where it began, not from the frame before")
    void fromTheStart() {
        ESObject[] objects = tree();
        ESObject a = objects[0], b = objects[1];
        Vector3f bWas = b.transform().position();
        var group = new SelectionTransform(b, () -> List.of(a, b));
        group.begin();
        group.position(new Vector3f(bWas).add(1f, 0f, 0f));
        group.position(new Vector3f(bWas).add(2f, 0f, 0f));
        group.end();
        assertNear(new Vector3f(3f, 0f, 0f), a.transform().position(), "two, not three, from where a began");
    }
}

package com.lowdragmc.entitystudio.client.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** {@link ObjectAnchor}: the object's place in its tree, and nothing once the tree is destroyed. */
class ObjectAnchorTest {

    @Test
    void anObjectIsWhereItsTreePutsIt() {
        ESObject root = new ESObject("Root");
        ESObject child = new ESObject("Child");
        root.addChild(child);
        PrefabInstance.in(ESAssets.NONE).editor(true).adopt(root);
        root.transform().localPosition().set(10f, 0f, 0f);
        child.transform().localPosition().set(0f, 1f, 0f);

        ObjectAnchor anchor = new ObjectAnchor(child);
        Matrix4f world = new Matrix4f();
        assertTrue(anchor.world(world));
        assertEquals(
                new Vector3f(10f, 1f, 0f),
                world.getTranslation(new Vector3f()),
                "the parent's 10 plus the child's own 1: tree space is the preview's world");
        assertTrue(anchor.alive());
    }

    @Test
    void aDestroyedTreeAnswersNothing() {
        ESObject root = new ESObject("Root");
        PrefabInstance tree = PrefabInstance.in(ESAssets.NONE).editor(true).adopt(root);
        ObjectAnchor anchor = new ObjectAnchor(root);
        assertTrue(anchor.alive());
        tree.destroy();
        assertFalse(anchor.alive());
        assertFalse(anchor.world(new Matrix4f()));
    }

    @Test
    void anObjectOutsideAnyTreeIsNowhere() {
        ObjectAnchor anchor = new ObjectAnchor(new ESObject("Loose"));
        assertFalse(anchor.world(new Matrix4f()));
        assertFalse(anchor.alive());
    }
}

package com.lowdragmc.entitystudio.client.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** An effect hung on an anchor that is scaled — a Mixamo bone's 0.01, a body grown twice the size — turns as the anchor does. */
class FxPlacementTest {

    @Test
    void anEffectOnAScaledObjectTurnsWithItAndItsOffsetScales() {
        ESObject root = new ESObject("Root");
        ESObject hand = new ESObject("Hand");
        root.addChild(hand);
        PrefabInstance.in(ESAssets.NONE).editor(true).adopt(root);
        Quaternionf turned =
                new Quaternionf().rotationY((float) Math.toRadians(70)).rotateX((float) Math.toRadians(25));
        root.transform().localRotation(turned);
        root.transform().localScale(new Vector3f(2f));
        hand.transform().localPosition().set(0f, 1f, 0f);

        Matrix4f world = new Matrix4f();
        assertTrue(new ObjectAnchor(hand).world(world));
        Quaternionf authored = new Quaternionf().rotationZ(0.4f);
        Vector3f position = new Vector3f();
        Quaternionf orientation = new Quaternionf();
        FxAnchor.place(world, new Vector3f(0.5f, 0f, 0f), authored, position, orientation);

        assertEquals(1, orientation.lengthSquared(), 1e-4f, "a turn, not a turn and a scale: " + orientation);
        Quaternionf expected = new Quaternionf(turned).mul(authored);
        assertEquals(1, Math.abs(expected.dot(orientation)), 1e-4f, expected + " / " + orientation);
        Vector3f at = turned.transform(new Vector3f(0.5f, 1f, 0f)).mul(2f);
        assertTrue(at.equals(position, 1e-4f), "the offset at the anchor's scale: " + at + " / " + position);
    }
}

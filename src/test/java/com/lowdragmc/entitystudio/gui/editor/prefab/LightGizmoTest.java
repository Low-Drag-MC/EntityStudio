package com.lowdragmc.entitystudio.gui.editor.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.light.LightComponent;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import oshi.util.tuples.Pair;

/** What is drawn of how far a light reaches: every point of it as far from the light as the light reaches. */
class LightGizmoTest {

    @Test
    void aPointLightsReachIsASphereOfItsRange() {
        List<Pair<Vector3f, Vector3f>> edges = LightGizmo.reach(LightComponent.Type.POINT, 6f, 30f);
        assertFalse(edges.isEmpty());
        float furthestX = 0f;
        float furthestY = 0f;
        float furthestZ = 0f;
        for (Pair<Vector3f, Vector3f> edge : edges) {
            // Minecraft's sine is a table: good to a thousandth of a block at this size
            assertEquals(6f, edge.getA().length(), 1e-3f);
            assertEquals(6f, edge.getB().length(), 1e-3f);
            furthestX = Math.max(furthestX, Math.abs(edge.getA().x));
            furthestY = Math.max(furthestY, Math.abs(edge.getA().y));
            furthestZ = Math.max(furthestZ, Math.abs(edge.getA().z));
        }
        assertTrue(furthestX > 5.9f && furthestY > 5.9f && furthestZ > 5.9f, "round every way, not one circle");
    }

    /** A spot shines down its own −Z: the rim is where the outer angle meets the range, the lines come from the light. */
    @Test
    void aSpotLightsReachIsItsConeDownItsOwnFront() {
        List<Pair<Vector3f, Vector3f>> edges = LightGizmo.reach(LightComponent.Type.SPOT, 10f, 30f);
        int fromTheLight = 0;
        for (Pair<Vector3f, Vector3f> edge : edges) {
            if (edge.getA().length() < 1e-6f) {
                fromTheLight++;
            } else {
                onTheCone(edge.getA(), 10f, 30f);
            }
            onTheCone(edge.getB(), 10f, 30f);
        }
        assertEquals(4, fromTheLight);

        for (Pair<Vector3f, Vector3f> edge : LightGizmo.rim(10f, 20f)) {
            onTheCone(edge.getA(), 10f, 20f);
        }
        assertTrue(LightGizmo.reach(LightComponent.Type.SPOT, 0f, 30f).isEmpty(), "a light that reaches nowhere");
    }

    private static void onTheCone(Vector3f point, float range, float angle) {
        assertEquals(range, point.length(), 1e-3f);
        double off = Math.toDegrees(Math.acos(-point.z / point.length()));
        assertEquals(angle, off, 1e-2, "degrees off its front, which is −Z");
    }
}

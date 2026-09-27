package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.FollowCameraComponent;
import org.joml.Vector3f;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import oshi.util.tuples.Pair;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The drawing has to say what the component says.</b>
 *
 * <p>A gizmo exists to be looked at, so the failure mode is not a crash — it is a picture that is
 * confidently wrong, and an author who drags an object to where the drawing told them the camera
 * would be. These are the numbers behind the drawing; where the camera <i>is</i> is
 * {@code FollowCameraComponent.restingView}'s, held by {@code CameraAimGameTest} and {@code es_camera}.
 */
class FollowCameraGizmoTest {

    private static float nearHalfHeight(List<Pair<Vector3f, Vector3f>> edges) {
        // the apex is at the origin, so every near corner is one of the four rays' far ends
        return Math.abs(edges.get(0).getB().y);
    }

    private static float nearHalfWidth(List<Pair<Vector3f, Vector3f>> edges) {
        return Math.abs(edges.get(0).getB().x);
    }

    private static float nearDepth(List<Pair<Vector3f, Vector3f>> edges) {
        return -edges.get(0).getB().z;
    }

    /**
     * ⭐ The angle at the apex <b>is</b> the field of view, which is the whole claim the drawing
     * makes. A frustum drawn at a fixed spread would look like a camera and mean nothing.
     */
    @Test
    void theSpreadIsTheFieldOfView() {
        List<Pair<Vector3f, Vector3f>> edges = FollowCameraGizmo.frustum(90f, 16f / 9f);

        // at 90 degrees the half-angle is 45, so the near rectangle is as tall as it is deep
        assertEquals(nearDepth(edges), nearHalfHeight(edges), 1e-4f);
        assertTrue(nearDepth(edges) > 0f, "and it opens ahead of the lens, down -Z");
    }

    /** And it moves with the setting rather than being drawn once and left. */
    @Test
    void aNarrowerFieldOfViewIsANarrowerCone() {
        assertTrue(nearHalfHeight(FollowCameraGizmo.frustum(30f, 1f))
                        < nearHalfHeight(FollowCameraGizmo.frustum(110f, 1f)),
                "30 degrees has to draw narrower than 110");
    }

    /** The picture's shape is the game window's: the field of view is vertical, the width follows. */
    @Test
    void theConeIsTheShapeOfThePicture() {
        List<Pair<Vector3f, Vector3f>> edges = FollowCameraGizmo.frustum(60f, 2f);

        assertEquals(2f * nearHalfHeight(edges), nearHalfWidth(edges), 1e-4f);
    }

    /**
     * ⭐⭐ The arm goes from the object up to the pivot and back to the lens — the path the game's
     * camera takes — and a leg of no length is not drawn.
     */
    @Test
    void theArmRunsFromTheObjectThroughThePivotToTheLens() {
        CameraView view = new CameraView();
        view.pivot.set(0f, 1.62f, 0f);
        view.position.set(0f, 1.62f, 4f);

        List<Pair<Vector3f, Vector3f>> edges = FollowCameraGizmo.arm(new Vector3f(), view);

        assertEquals(new Vector3f(), edges.get(0).getA(), "it starts at the object");
        assertEquals(view.pivot, edges.get(0).getB(), "and rises to the pivot");
        assertEquals(view.pivot, edges.get(1).getA(), "then leaves the pivot");
        assertEquals(view.position, edges.get(1).getB(), "for the lens");

        // a camera on its pivot in first person, on an object that is the pivot: only the cross
        CameraView onPivot = new CameraView();
        assertEquals(3, FollowCameraGizmo.arm(new Vector3f(), onPivot).size(),
                "no zero-length legs, just the cross");
    }

    /**
     * ⚠️⚠️ The pick box is the marker, <b>on the lens</b>: the marker is the thing being clicked, so
     * the box has its size, and it is wherever the lens is drawn — for a bare camera, the arm's
     * length behind a player's eyes.
     */
    @Test
    @DisplayName("the pick box is the marker, where the lens is")
    void thePickBoxIsOnTheLens() {
        FollowCameraComponent camera = new FollowCameraComponent();
        camera.distance = 4f;

        var bounds = new FollowCameraGizmo().pickShape(camera).bounds();
        Vector3f lens = camera.restingView(true, new CameraView()).position;

        assertEquals(2f * FollowCameraGizmo.MARKER, (float) (bounds.maxX - bounds.minX), 1e-4f);
        assertEquals(lens.z, (float) bounds.getCenter().z, 1e-4f, "on the lens, behind the eyes");
        assertEquals(lens.y, (float) bounds.getCenter().y, 1e-4f, "at their height");
    }

    /** And it says which way is forward, or a camera and a cube look the same until it is selected. */
    @Test
    @DisplayName("the marker has a nose, pointing the way the camera faces")
    void theMarkerShowsItsFront() {
        float furthestForward = 0f;
        for (var edge : FollowCameraGizmo.marker()) {
            furthestForward = Math.min(furthestForward, Math.min(edge.getA().z, edge.getB().z));
        }

        assertTrue(furthestForward < -FollowCameraGizmo.MARKER,
                "nothing reaches past the box along -Z, so there is no nose: " + furthestForward);
    }
}

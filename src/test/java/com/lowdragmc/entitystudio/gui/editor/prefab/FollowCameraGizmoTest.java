package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.camera.FollowCameraComponent;
import org.joml.Vector3f;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import oshi.util.tuples.Pair;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The frustum has to say what the component says.</b>
 *
 * <p>A gizmo exists to be looked at, so the failure mode is not a crash — it is a picture that is
 * confidently wrong, and an author who drags an object to where the drawing told them the camera
 * would be. These are the numbers behind the drawing.
 */
class FollowCameraGizmoTest {

    private static float nearHalfHeight(List<Pair<Vector3f, Vector3f>> edges) {
        // the apex is at the origin, so every near corner is one of the four rays' far ends
        return Math.abs(edges.get(0).getB().y);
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
        FollowCameraComponent camera = new FollowCameraComponent();
        camera.fov = 90f;

        List<Pair<Vector3f, Vector3f>> edges = FollowCameraGizmo.frustum(camera);

        // at 90 degrees the half-angle is 45, so the near rectangle is as tall as it is deep
        assertEquals(nearDepth(edges), nearHalfHeight(edges), 1e-4f);
    }

    /** And it moves with the setting rather than being drawn once and left. */
    @Test
    void aNarrowerFieldOfViewIsANarrowerCone() {
        FollowCameraComponent narrow = new FollowCameraComponent();
        narrow.fov = 30f;
        FollowCameraComponent wide = new FollowCameraComponent();
        wide.fov = 110f;

        assertTrue(nearHalfHeight(FollowCameraGizmo.frustum(narrow))
                        < nearHalfHeight(FollowCameraGizmo.frustum(wide)),
                "30 degrees has to draw narrower than 110");
    }

    /**
     * ⚠️ A camera with no FOV of its own is not a camera with no cone.
     *
     * <p>Zero means "leave the player's setting alone" ({@link FollowCameraComponent#fov}), and a
     * frustum that took it literally would collapse to a line — an author adding a camera to change
     * the third-person distance would see nothing and conclude the component does nothing.
     */
    @Test
    void aCameraWithNoOpinionStillDrawsACone() {
        List<Pair<Vector3f, Vector3f>> edges = FollowCameraGizmo.frustum(new FollowCameraComponent());

        assertTrue(nearHalfHeight(edges) > 0.1f,
                "an unconfigured camera drew a cone " + nearHalfHeight(edges) + " tall");
    }

    /**
     * ⚠️⚠️ The arm runs <b>backwards</b>, which is the one direction in here that is easy to get
     * wrong and impossible to see is wrong: a stalk drawn forwards sits inside the cone and reads as
     * a lens rather than as the four blocks the camera is actually pulled back by.
     */
    @Test
    void theArmRunsBehindTheCameraAndNotThroughIt() {
        FollowCameraComponent camera = new FollowCameraComponent();
        camera.distance = 4f;

        List<Pair<Vector3f, Vector3f>> edges = FollowCameraGizmo.frustum(camera);
        Vector3f armEnd = edges.get(edges.size() - 1).getB();

        assertEquals(4f, armEnd.z, 1e-4f, "the arm's far end, on the opposite side from the cone");
        assertTrue(nearDepth(edges) > 0f, "and the cone points the other way");
    }

    /** A camera sitting at the eyes has no arm to draw, and must not draw a zero-length one. */
    @Test
    void aZeroArmIsNotDrawn() {
        FollowCameraComponent camera = new FollowCameraComponent();
        camera.distance = 0f;

        assertEquals(8, FollowCameraGizmo.frustum(camera).size(),
                "the four rays and the near rectangle, and nothing else");
    }

    /**
     * ⚠️⚠️ The marker and the pick box are the same size on purpose: the marker <b>is</b> the thing
     * being clicked, so one drawn smaller than what it picks takes clicks off empty space, and one
     * drawn larger looks clickable where it is not.
     */
    @Test
    @DisplayName("the always-drawn marker matches what a click can hit")
    void theMarkerIsThePickBox() {
        var bounds = new FollowCameraGizmo().pickShape(new FollowCameraComponent()).bounds();

        assertEquals(FollowCameraGizmo.MARKER, (float) bounds.maxX, 1e-4f);
        assertEquals(-FollowCameraGizmo.MARKER, (float) bounds.minX, 1e-4f);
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
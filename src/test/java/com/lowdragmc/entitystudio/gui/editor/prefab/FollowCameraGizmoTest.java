package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.camera.FollowCameraComponent;
import org.joml.Vector3f;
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

        List<Pair<Vector3f, Vector3f>> edges = FollowCameraGizmo.edges(camera);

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

        assertTrue(nearHalfHeight(FollowCameraGizmo.edges(narrow))
                        < nearHalfHeight(FollowCameraGizmo.edges(wide)),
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
        List<Pair<Vector3f, Vector3f>> edges = FollowCameraGizmo.edges(new FollowCameraComponent());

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

        List<Pair<Vector3f, Vector3f>> edges = FollowCameraGizmo.edges(camera);
        Vector3f armEnd = edges.get(edges.size() - 1).getB();

        assertEquals(4f, armEnd.z, 1e-4f, "the arm's far end, on the opposite side from the cone");
        assertTrue(nearDepth(edges) > 0f, "and the cone points the other way");
    }

    /** A camera sitting at the eyes has no arm to draw, and must not draw a zero-length one. */
    @Test
    void aZeroArmIsNotDrawn() {
        FollowCameraComponent camera = new FollowCameraComponent();
        camera.distance = 0f;

        assertEquals(8, FollowCameraGizmo.edges(camera).size(),
                "the four rays and the near rectangle, and nothing else");
    }
}

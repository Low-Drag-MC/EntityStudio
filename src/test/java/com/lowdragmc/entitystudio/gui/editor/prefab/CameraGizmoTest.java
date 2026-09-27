package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.world.entity.player.Player;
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
 * {@code CameraComponent.restView}'s, held by {@code CameraAimGameTest} and {@code es_camera}.
 */
class CameraGizmoTest {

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
        List<Pair<Vector3f, Vector3f>> edges = CameraGizmo.frustum(90f, 16f / 9f);

        // at 90 degrees the half-angle is 45, so the near rectangle is as tall as it is deep
        assertEquals(nearDepth(edges), nearHalfHeight(edges), 1e-4f);
        assertTrue(nearDepth(edges) > 0f, "and it opens ahead of the lens, down -Z");
    }

    /** And it moves with the setting rather than being drawn once and left. */
    @Test
    void aNarrowerFieldOfViewIsANarrowerCone() {
        assertTrue(nearHalfHeight(CameraGizmo.frustum(30f, 1f))
                        < nearHalfHeight(CameraGizmo.frustum(110f, 1f)),
                "30 degrees has to draw narrower than 110");
    }

    /** The picture's shape is the game window's: the field of view is vertical, the width follows. */
    @Test
    void theConeIsTheShapeOfThePicture() {
        List<Pair<Vector3f, Vector3f>> edges = CameraGizmo.frustum(60f, 2f);

        assertEquals(2f * nearHalfHeight(edges), nearHalfWidth(edges), 1e-4f);
    }

    /**
     * ⭐⭐ An arm is drawn from its object up to the pivot and back to its end — the path the game's
     * camera takes — for a body standing still: a player's eyes, the arm's length behind them.
     */
    @Test
    void theArmRunsFromItsObjectThroughThePivotToItsEnd() {
        ESObject boom = new ESObject("CameraBoom");
        SpringArmComponent arm = boom.addComponent(new SpringArmComponent());
        arm.targetArmLength = 4f;

        List<Pair<Vector3f, Vector3f>> edges = SpringArmGizmo.edges(arm, boom);

        float eyes = Player.DEFAULT_EYE_HEIGHT;
        assertClose(new Vector3f(), edges.get(0).getA(), "it starts at the object");
        assertClose(new Vector3f(0f, eyes, 0f), edges.get(0).getB(), "and rises to the pivot");
        assertClose(new Vector3f(0f, eyes, 0f), edges.get(1).getA(), "then leaves the pivot");
        assertClose(new Vector3f(0f, eyes, 4f), edges.get(1).getB(), "for the end, behind the eyes");
    }

    /** A leg of no length is not drawn: an arm with no length is its object's stalk and two crosses. */
    @Test
    void aLegOfNoLengthIsNotDrawn() {
        ESObject boom = new ESObject("CameraBoom");
        SpringArmComponent arm = boom.addComponent(new SpringArmComponent());
        arm.targetArmLength = 0f;

        List<Pair<Vector3f, Vector3f>> edges = SpringArmGizmo.edges(arm, boom);

        // the stalk, then a cross of three lines at the pivot and another at the end
        assertEquals(1 + 3 + 3, edges.size(), "no zero-length arm, just the stalk and the crosses");
    }

    /**
     * A camera with no arm hangs off vanilla's own, drawn like any arm: from its object up to the eyes,
     * then four blocks back — where third person puts it with no arm authored.
     */
    @Test
    void aCameraWithNoArmHangsOffVanillasArm() {
        ESObject carrier = new ESObject("Camera");
        CameraComponent camera = carrier.addComponent(new CameraComponent());
        CameraView view = camera.restView(true, new CameraView());

        List<Pair<Vector3f, Vector3f>> edges = SpringArmGizmo.edges(carrier, view);

        float eyes = Player.DEFAULT_EYE_HEIGHT;
        assertClose(new Vector3f(), edges.get(0).getA(), "from the object");
        assertClose(new Vector3f(0f, eyes, 0f), edges.get(0).getB(), "up to the eyes");
        assertClose(new Vector3f(0f, eyes, CameraComponent.VANILLA_ARM_LENGTH), edges.get(1).getB(),
                "and back along vanilla's arm to the lens");
    }

    /**
     * ⚠️⚠️ The pick box is the marker, <b>on the lens</b>: the marker is the thing being clicked, so
     * the box has its size, and it is wherever the lens is drawn — for a bare camera, the end of
     * vanilla's arm behind a player's eyes.
     */
    @Test
    @DisplayName("the pick box is the marker, where the lens is")
    void thePickBoxIsOnTheLens() {
        CameraComponent camera = new CameraComponent();

        var bounds = new CameraGizmo().pickShape(camera).bounds();
        var lens = camera.restView(true, new CameraView()).position;

        assertEquals(2f * CameraGizmo.MARKER, (float) (bounds.maxX - bounds.minX), 1e-4f);
        assertEquals(CameraComponent.VANILLA_ARM_LENGTH, lens.z, 1e-4, "the lens is behind the eyes");
        assertEquals(lens.z, bounds.getCenter().z, 1e-4, "and the box is on it");
        assertEquals(lens.y, bounds.getCenter().y, 1e-4, "at the eyes' height");
    }

    /** And it says which way is forward, or a camera and a cube look the same until it is selected. */
    @Test
    @DisplayName("the marker has a nose, pointing the way the camera faces")
    void theMarkerShowsItsFront() {
        float furthestForward = 0f;
        for (var edge : CameraGizmo.marker()) {
            furthestForward = Math.min(furthestForward, Math.min(edge.getA().z, edge.getB().z));
        }

        assertTrue(furthestForward < -CameraGizmo.MARKER,
                "nothing reaches past the box along -Z, so there is no nose: " + furthestForward);
    }

    private static void assertClose(Vector3f expected, Vector3f actual, String what) {
        assertEquals(0f, expected.distance(actual), 1e-4f, what + ": expected " + expected + ", got " + actual);
    }
}

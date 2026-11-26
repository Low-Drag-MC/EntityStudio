package com.lowdragmc.entitystudio.gui.editor.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.List;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3f;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import oshi.util.tuples.Pair;

/**
 * The drawing has to say what the component says.
 *
 * <p>A gizmo's failure is not a crash but a confidently wrong picture, and an author who drags an object to where
 * the drawing said the camera would be. These are the numbers behind the drawing; where the camera is is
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
     * The angle at the apex is the field of view, which is the whole claim the drawing makes. A frustum drawn at a
     * fixed spread would look like a camera and mean nothing.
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
        assertTrue(
                nearHalfHeight(CameraGizmo.frustum(30f, 1f)) < nearHalfHeight(CameraGizmo.frustum(110f, 1f)),
                "30 degrees has to draw narrower than 110");
    }

    /** The picture's shape is the game window's: the field of view is vertical, the width follows. */
    @Test
    void theConeIsTheShapeOfThePicture() {
        List<Pair<Vector3f, Vector3f>> edges = CameraGizmo.frustum(60f, 2f);

        assertEquals(2f * nearHalfHeight(edges), nearHalfWidth(edges), 1e-4f);
    }

    /**
     * An arm is drawn from its object up to the pivot and back to its end — the path the game's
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
        assertClose(
                new Vector3f(0f, eyes, CameraComponent.VANILLA_ARM_LENGTH),
                edges.get(1).getB(),
                "and back along vanilla's arm to the lens");
    }

    /**
     * The pick box is the marker, on the lens, in the terms the proxy reads it in:
     * relative to the object's origin and at its scale, which the proxy puts back. The camera sits on
     * an object both moved and scaled in a tree, so the subtraction and the scale are both on the path
     * — and the lens is where third person puts a camera with no arm: four blocks behind the eyes the
     * object offsets.
     */
    @Test
    @DisplayName("the pick box is the marker, where the lens is, in its object's terms")
    void thePickBoxIsOnTheLens() {
        ESObject root = new ESObject("Root");
        ESObject carrier = new ESObject("Camera");
        carrier.transform().localPosition(0.5f, 0.25f, 0f);
        carrier.transform().localScale(2f, 2f, 2f);
        CameraComponent camera = carrier.addComponent(new CameraComponent());
        root.addChild(carrier);
        PrefabInstance.in(ESAssets.NONE).editor(true).adopt(root);

        var bounds = new CameraGizmo().pickShape(camera).bounds();

        // the lens is at (0.5, 1.62 + 0.25, 4) in the prefab: (0, 1.62, 4) from the object, halved
        float eyes = Player.DEFAULT_EYE_HEIGHT;
        assertEquals(0.0, bounds.getCenter().x, 1e-4);
        assertEquals(eyes / 2f, bounds.getCenter().y, 1e-4);
        assertEquals(CameraComponent.VANILLA_ARM_LENGTH / 2f, bounds.getCenter().z, 1e-4);
        assertEquals(
                CameraGizmo.MARKER,
                (float) (bounds.maxX - bounds.minX),
                1e-4f,
                "the marker's width, over the object's scale of two");
    }

    /**
     * A first-person camera is drawn where first person puts it — at the eyes — and its pick box with it: it was once
     * drawn four blocks back, where third person would put a camera it is never used for. One for either perspective
     * is drawn in third person, as the camera preview first shows it.
     */
    @Test
    void aFirstPersonCameraIsDrawnAtTheEyes() {
        ESObject root = new ESObject("Root");
        ESObject head = new ESObject("Head");
        CameraComponent firstPerson = head.addComponent(new CameraComponent());
        firstPerson.perspective = PerspectiveFilter.FIRST_PERSON;
        root.addChild(head);
        ESObject behind = new ESObject("Any");
        CameraComponent either = behind.addComponent(new CameraComponent());
        root.addChild(behind);
        PrefabInstance.in(ESAssets.NONE).editor(true).adopt(root);

        float eyes = Player.DEFAULT_EYE_HEIGHT;
        CameraView first = CameraGizmo.restView(firstPerson);
        assertClose(new Vector3f(0f, eyes, 0f), first.position.get(new Vector3f()), "the first-person lens");
        assertEquals(eyes, new CameraGizmo().pickShape(firstPerson).bounds().getCenter().y, 1e-4, "and its pick box");
        assertEquals(0.0, new CameraGizmo().pickShape(firstPerson).bounds().getCenter().z, 1e-4);

        CameraView any = CameraGizmo.restView(either);
        assertClose(
                new Vector3f(0f, eyes, CameraComponent.VANILLA_ARM_LENGTH),
                any.position.get(new Vector3f()),
                "the one for either perspective, in third person");
    }

    /** An arm's pick box is on its pivot — the eyes its object offsets — in the same terms. */
    @Test
    void anArmsPickBoxIsOnItsPivot() {
        ESObject root = new ESObject("Root");
        ESObject boom = new ESObject("CameraBoom");
        boom.transform().localPosition(1f, 0f, 0f);
        boom.transform().localScale(2f, 2f, 2f);
        SpringArmComponent arm = boom.addComponent(new SpringArmComponent());
        root.addChild(boom);
        PrefabInstance.in(ESAssets.NONE).editor(true).adopt(root);

        var bounds = new SpringArmGizmo().pickShape(arm).bounds();

        // the pivot is at (1, 1.62, 0) in the prefab: (0, 1.62, 0) from the object, halved
        assertEquals(0.0, bounds.getCenter().x, 1e-4);
        assertEquals(Player.DEFAULT_EYE_HEIGHT / 2f, bounds.getCenter().y, 1e-4);
        assertEquals(0.0, bounds.getCenter().z, 1e-4);
    }

    /** And it says which way is forward, or a camera and a cube look the same until it is selected. */
    @Test
    @DisplayName("the marker has a nose, pointing the way the camera faces")
    void theMarkerShowsItsFront() {
        float furthestForward = 0f;
        for (var edge : CameraGizmo.marker()) {
            furthestForward = Math.min(furthestForward, Math.min(edge.getA().z, edge.getB().z));
        }

        assertTrue(
                furthestForward < -CameraGizmo.MARKER,
                "nothing reaches past the box along -Z, so there is no nose: " + furthestForward);
    }

    private static void assertClose(Vector3f expected, Vector3f actual, String what) {
        assertEquals(0f, expected.distance(actual), 1e-4f, what + ": expected " + expected + ", got " + actual);
    }
}

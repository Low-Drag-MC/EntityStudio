package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.physics.AngularDriveMode;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.core.physics.SwingShape;
import java.io.File;
import java.util.Set;
import java.util.stream.Collectors;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A ragdoll exported from Blender 5.2 by the {@code KHR_physics_rigid_bodies} add-on (0.6.1; the scene is
 * {@code importer/khr_ragdoll_blender.py}): Hips → Spine → Head, Arm_L off the Spine and Tail off the Hips, a rigid body per bone
 * that the bone follows by Child Of — exported with the add-on's Reparent RB Bones, so each body's node sits between a bone
 * and its parent and becomes a joint of the skeleton the body hangs on. Spine on Hips is a Generic constraint with an
 * uneven limit, Head on Spine a Point, Arm_L on Spine a Hinge, Tail on Hips a Generic Spring with a soft limit and an
 * acceleration drive; the Tail's collider is the add-on's convex hull of its cone, which it names by mesh.
 */
class KhrPhysicsBlenderTest {

    private static final float EPS = 1e-3f;
    private static ImportResult result;
    private static PhysicsAsset asset;

    @BeforeAll
    static void importIt() throws Exception {
        result = imported(new ImportSettings(1f, false, true, false, 0f).withPhysicsAssetCreated(true));
        asset = result.physics();
    }

    private static ImportResult imported(ImportSettings settings) throws Exception {
        File file = new File(KhrPhysicsBlenderTest.class
                .getResource("/importer/khr_ragdoll.gltf")
                .toURI());
        ImportResult imported = ImportPhysics.withPhysics(new GltfImporter().importModel(file, settings), settings);
        assertTrue(imported.success(), "issues: " + imported.issues());
        assertNotNull(imported.physics(), "issues: " + imported.issues());
        return imported;
    }

    @Test
    void itsBodiesAreTheFilesNotFitted() {
        assertTrue(result.issues().stream().anyMatch(issue -> issue.code().equals("physics_from_file")));
        assertTrue(
                result.issues().stream().noneMatch(issue -> issue.code().equals("physics_joint_approximated")),
                "every joint Blender writes is held exactly: " + result.issues());
        assertEquals(
                Set.of("RB_Hips", "RB_Spine", "RB_Arm_L", "RB_Head", "RB_Tail"),
                asset.bodies.stream().map(body -> body.bone).collect(Collectors.toSet()));
        assertEquals(4, asset.constraints.size());
        for (PhysicsBody body : asset.bodies) {
            assertEquals(PhysicsType.DEFAULT, body.physicsType, body.bone);
            assertTrue(body.overrideMass, body.bone);
        }
        assertEquals(10, asset.body("RB_Hips").massKg, EPS);
        assertEquals(0.5f, asset.body("RB_Tail").gravityScale, EPS);
        assertTrue(
                result.skeleton().indexOf("Spine") > result.skeleton().indexOf("RB_Spine"),
                "the bone hangs under its body's node");
    }

    @Test
    void itsShapesAreBlendersFitted() {
        PhysicsShape box = asset.body("RB_Hips").shapes.getFirst();
        assertEquals(PhysicsShape.Kind.BOX, box.kind);
        assertTrue(new Vector3f(0.15f, 0.125f, 0.1f).equals(box.halfExtents, EPS), "" + box.halfExtents);
        PhysicsShape spine = asset.body("RB_Spine").shapes.getFirst();
        assertEquals(PhysicsShape.Kind.CAPSULE, spine.kind);
        assertEquals(0.12f, spine.radius, EPS);
        assertEquals(0.055f, spine.halfHeight, EPS);
        PhysicsShape arm = asset.body("RB_Arm_L").shapes.getFirst();
        assertEquals(PhysicsShape.Kind.CAPSULE, arm.kind);
        assertEquals(0.06f, arm.radius, EPS);
        assertEquals(PhysicsShape.Kind.SPHERE, asset.body("RB_Head").shapes.getFirst().kind);
        PhysicsShape tail = asset.body("RB_Tail").shapes.getFirst();
        assertEquals(PhysicsShape.Kind.CONVEX, tail.kind, "the cone's hull, named by mesh");
        assertEquals(16, tail.convexPoints.length / 3, "8 around the base, 8 around the tip");
    }

    /** Blender's constraint is one empty: both ends' frames are where it is, so at rest the joint pulls nothing. */
    @Test
    void eachJointsTwoFramesMeetAtRest() {
        framesMeet(result);
    }

    /** Imported as a new model is — turned to face forward, brought to its height — the frames still meet, the shapes scaled. */
    @Test
    void aBakeTurnsAndScalesItWhole() throws Exception {
        ImportResult baked = imported(ImportSettings.DEFAULT.withFitHeight(1.9f).withPhysicsAssetCreated(true));
        framesMeet(baked);
        float scale = baked.physics().body("RB_Head").shapes.getFirst().radius
                / asset.body("RB_Head").shapes.getFirst().radius;
        assertTrue(Math.abs(scale - 1) > 0.01f, "brought to its height: " + scale);
        assertEquals(0.12f * scale, baked.physics().body("RB_Spine").shapes.getFirst().radius, EPS);
        assertEquals(
                asset.constraintBetween("RB_Arm_L", "RB_Spine").profile.lowerTwistLimit,
                baked.physics().constraintBetween("RB_Arm_L", "RB_Spine").profile.lowerTwistLimit,
                0.01f);
    }

    private static void framesMeet(ImportResult result) {
        for (PhysicsConstraint constraint : result.physics().constraints) {
            Matrix4f parent = bone(result, constraint.parentBone), child = bone(result, constraint.childBone);
            Vector3f parentAt = parent.transformPosition(new Vector3f(constraint.parentPosition));
            Vector3f childAt = child.transformPosition(new Vector3f(constraint.childPosition));
            assertTrue(parentAt.equals(childAt, EPS), constraint.childBone + ": " + parentAt + " vs " + childAt);
            Quaternionf parentTurn =
                    parent.getUnnormalizedRotation(new Quaternionf()).mul(constraint.parentRotation);
            Quaternionf childTurn =
                    child.getUnnormalizedRotation(new Quaternionf()).mul(constraint.childRotation);
            assertTrue(
                    Math.abs(parentTurn.dot(childTurn)) > 1 - EPS,
                    constraint.childBone + ": " + parentTurn + " vs " + childTurn);
        }
    }

    private static Matrix4f bone(ImportResult result, String name) {
        return result.skeleton()
                .bindComponentTransform(result.skeleton().indexOf(name), new Matrix4f(), new Matrix4f());
    }

    @Test
    void theGenericTwistsAboutTheSpineWithItsUnevenLimit() {
        PhysicsConstraint spine = asset.constraintBetween("RB_Spine", "RB_Hips");
        assertNotNull(spine);
        assertEquals("RB_Hips", spine.parentBone);
        ConstraintProfile p = spine.profile;
        assertEquals(JointMotion.LOCKED, p.linearXMotion);
        assertEquals(JointMotion.LOCKED, p.linearYMotion);
        assertEquals(JointMotion.LOCKED, p.linearZMotion);
        // Blender's Z (up, along the spine) carries the -10..40 limit; exported as glTF's Y
        assertTrue(new Vector3f(0, 1, 0).equals(spine.parentRotation.transform(new Vector3f(1, 0, 0)), EPS));
        assertEquals(JointMotion.LIMITED, p.twistMotion);
        assertEquals(-10, p.lowerTwistLimit, 0.01f);
        assertEquals(40, p.upperTwistLimit, 0.01f);
        assertEquals(30, p.swing1Limit, 0.01f, "Blender's X");
        assertEquals(20, p.swing2Limit, 0.01f, "Blender's Y");
        assertEquals(SwingShape.PYRAMID, p.swingShape, "each axis on its own, as Blender's are");
        assertTrue(p.disableCollision);
    }

    @Test
    void thePointIsABallAndTheHingeTurnsAboutItsAxis() {
        ConstraintProfile point = asset.constraintBetween("RB_Head", "RB_Spine").profile;
        assertEquals(JointMotion.LOCKED, point.linearXMotion);
        assertEquals(JointMotion.FREE, point.twistMotion);
        assertEquals(JointMotion.FREE, point.swing1Motion);
        assertEquals(JointMotion.FREE, point.swing2Motion);

        PhysicsConstraint hinge = asset.constraintBetween("RB_Arm_L", "RB_Spine");
        assertNotNull(hinge);
        ConstraintProfile p = hinge.profile;
        assertEquals(JointMotion.LOCKED, p.swing1Motion);
        assertEquals(JointMotion.LOCKED, p.swing2Motion);
        assertEquals(-90, p.lowerTwistLimit, 0.01f);
        assertEquals(10, p.upperTwistLimit, 0.01f);
        // the hinge empty's Z, turned to Blender's -Y: glTF's +Z
        assertTrue(
                new Vector3f(0, 0, 1).equals(hinge.parentRotation.transform(new Vector3f(1, 0, 0)), EPS),
                "" + hinge.parentRotation.transform(new Vector3f(1, 0, 0)));
        Vector3f parentAnchor = new Vector3f(hinge.parentPosition), childAnchor = new Vector3f(hinge.childPosition);
        assertTrue(parentAnchor.length() > 0.1f && childAnchor.length() > 0.1f, "pivots off both bodies' centres");
    }

    /**
     * The drive turns about Blender's Y alone, so that is the twist — a swing drive would pull both swings — and the soft
     * limit about its X a swing on its own.
     */
    @Test
    void theSpringIsASoftLimitAndTheDriveAnAcceleration() {
        ConstraintProfile p = asset.constraintBetween("RB_Tail", "RB_Hips").profile;
        assertEquals(JointMotion.FREE, p.twistMotion);
        assertEquals(JointMotion.LIMITED, p.swing1Motion);
        assertEquals(25, p.swing1Limit, 0.01f);
        assertEquals(JointMotion.FREE, p.swing2Motion);
        assertTrue(p.swingLimitSettings.soft);
        assertEquals(40, p.swingLimitSettings.spring.stiffness, EPS);
        assertEquals(AngularDriveMode.TWIST_AND_SWING, p.angularDriveMode);
        assertTrue(p.twistDrive.positionDrive && p.twistDrive.velocityDrive);
        assertFalse(p.swingDrive.isOn());
        assertEquals(SpringSetting.Mode.FREQUENCY, p.twistDrive.spring.mode, "acceleration = per unit of mass");
        assertEquals(20, p.twistDrive.spring.springConstant(), 0.01f);
        assertEquals(2, p.twistDrive.spring.damperConstant(), 0.01f);
        assertTrue(new Quaternionf().rotationX(0.3f).equals(p.orientationTarget, EPS), "" + p.orientationTarget);
    }
}
